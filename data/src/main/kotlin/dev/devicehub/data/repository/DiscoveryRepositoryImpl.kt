package dev.devicehub.data.repository

import dev.devicehub.core.di.ApplicationScope
import dev.devicehub.core.di.IoDispatcher
import dev.devicehub.core.identity.DeviceIdentity
import dev.devicehub.core.network.AndroidNetworkProbe
import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.discovery.DiscoveredEndpoint
import dev.devicehub.domain.discovery.DiscoveryState
import dev.devicehub.domain.discovery.DiscoveryStatus
import dev.devicehub.domain.discovery.LanDiscoverySource
import dev.devicehub.domain.model.AutomationEvent
import dev.devicehub.domain.model.AutomationTriggerType
import dev.devicehub.domain.model.ConnectorProbe
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.DeviceEventType
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.Platform
import dev.devicehub.domain.model.Reachability
import dev.devicehub.domain.repository.AutomationRepository
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DiscoveryRepository
import dev.devicehub.link.LinkContract
import dev.devicehub.link.LinkHttpClient
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@Singleton
class DiscoveryRepositoryImpl @Inject constructor(
    private val sources: Set<@JvmSuppressWildcards LanDiscoverySource>,
    private val registry: DeviceConnectorRegistry,
    private val deviceRepository: DeviceRepository,
    private val automations: AutomationRepository,
    private val linkClient: LinkHttpClient,
    private val networkProbe: AndroidNetworkProbe,
    private val identity: DeviceIdentity,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : DiscoveryRepository {

    private val _state = MutableStateFlow(
        DiscoveryState(status = DiscoveryStatus.IDLE, sourceCount = sources.size),
    )
    override val state: StateFlow<DiscoveryState> = _state.asStateFlow()

    private val discovered = MutableStateFlow<Map<String, DiscoveredEndpoint>>(emptyMap())
    private var listeningJobs: List<Job> = emptyList()

    override fun observeDiscovered(): Flow<List<DiscoveredEndpoint>> =
        discovered.map { it.values.sortedByDescending { endpoint -> endpoint.discoveredAt } }

    override suspend fun startListening() = withContext(io) {
        if (listeningJobs.any { it.isActive }) return@withContext
        _state.update { it.copy(status = DiscoveryStatus.RUNNING, error = null) }
        listeningJobs = sources.map { source ->
            scope.launch {
                source.discover()
                    .catch { failure ->
                        _state.update {
                            it.copy(error = "Source ${source.displayName} : ${failure.message}")
                        }
                    }
                    .collect { endpoint -> handleEndpoint(endpoint) }
            }
        }
    }

    override suspend fun stopListening() = withContext(io) {
        listeningJobs.forEach { it.cancel() }
        listeningJobs = emptyList()
        _state.update { it.copy(status = DiscoveryStatus.STOPPED) }
    }

    override suspend fun scanNow(): List<Device> = withContext(io) {
        _state.update { it.copy(status = DiscoveryStatus.RUNNING, error = null) }
        val snapshot = networkProbe.snapshot()
        val found = mutableListOf<Device>()

        deviceRepository.observeDevices().first().forEach { refreshKnownDevice(it) }

        val subnet = snapshot.scannedSubnet
        if (subnet != null) {
            val semaphore = Semaphore(24)
            val probes = (1..254).map { hostSuffix ->
                async {
                    semaphore.withPermit {
                        val host = "$subnet.$hostSuffix"
                        probeLinkAgent(host)?.let { probe -> host to probe }
                    }
                }
            }.awaitAll().filterNotNull()

            probes.forEach { (host, probe) ->
                val existing = deviceRepository.getDevice(deviceIdFor(probe, host, probe.port))
                val device = persistProbe(probe, host, probe.port)
                found += device
                if (existing == null) {
                    automations.dispatch(AutomationEvent(AutomationTriggerType.NEW_DEVICE_DISCOVERED, device))
                }
            }
        }

        _state.update {
            it.copy(
                status = DiscoveryStatus.RUNNING,
                lastScanAt = System.currentTimeMillis(),
                error = if (subnet == null) "Aucun sous-réseau IPv4 détecté." else null,
            )
        }
        found.distinctBy { it.id }
    }

    override suspend fun probeHost(host: String, port: Int): Result<ConnectorProbe> = withContext(io) {
        runCatching {
            val info = linkClient.info(LinkTarget(host, port))
            ConnectorProbe(
                deviceId = info.id,
                name = info.name,
                platform = info.platformEnum,
                port = port,
                capabilities = info.capabilitySet,
                model = info.model,
                firmware = info.firmware,
            )
        }
    }

    private suspend fun handleEndpoint(endpoint: DiscoveredEndpoint) {
        discovered.update { current ->
            val key = "${endpoint.sourceId}:${endpoint.host}:${endpoint.port}"
            (current + (key to endpoint)).toList()
                .sortedByDescending { it.second.discoveredAt }
                .take(60)
                .toMap()
        }
        val connector = registry.byId(endpoint.connectorId)
            ?: throw ConnectorError.Unsupported("Connecteur inconnu ${endpoint.connectorId}")
        val probe = runCatching { connector.probe(endpoint.host, endpoint.port) }.getOrNull() ?: return
        val existing = deviceRepository.getDevice(deviceIdFor(probe, endpoint.host, endpoint.port))
        val device = persistProbe(probe, endpoint.host, endpoint.port)
        if (existing == null) {
            automations.dispatch(AutomationEvent(AutomationTriggerType.NEW_DEVICE_DISCOVERED, device))
        }
    }

    private suspend fun probeLinkAgent(host: String): ConnectorProbe? {
        if (networkProbe.tcpLatency(host, LinkContract.DEFAULT_PORT, timeoutMs = 220) == null) return null
        return runCatching {
            val info = linkClient.info(LinkTarget(host, LinkContract.DEFAULT_PORT))
            ConnectorProbe(
                deviceId = info.id,
                name = info.name,
                platform = info.platformEnum,
                port = LinkContract.DEFAULT_PORT,
                capabilities = info.capabilitySet,
                model = info.model,
                firmware = info.firmware,
            )
        }.getOrNull()
    }

    private suspend fun persistProbe(probe: ConnectorProbe, host: String, port: Int): Device {
        val id = deviceIdFor(probe, host, port)
        val existing = deviceRepository.getDevice(id)
        val now = System.currentTimeMillis()
        val device = (existing ?: Device(
            id = id,
            name = probe.name.ifBlank { host },
            host = host,
            port = port,
            platform = probe.platform,
            connectorId = connectorIdFor(probe.platform),
            category = DeviceCategory.defaultFor(probe.platform),
        )).copy(
            host = host,
            port = port,
            platform = probe.platform,
            capabilities = probe.capabilities,
            model = probe.model ?: existing?.model,
            firmware = probe.firmware ?: existing?.firmware,
            reachability = Reachability.ONLINE,
            lastSeenAt = now,
            lastLatencyMs = existing?.lastLatencyMs,
        )
        deviceRepository.saveDevice(device)
        if (existing == null) {
            deviceRepository.recordEvent(
                DeviceEvent(
                    deviceId = device.id,
                    deviceName = device.name,
                    type = DeviceEventType.DISCOVERED,
                    detail = "${device.host}:${device.port}",
                ),
            )
        } else if (!existing.isOnline) {
            deviceRepository.recordEvent(
                DeviceEvent(
                    deviceId = device.id,
                    deviceName = device.name,
                    type = DeviceEventType.CAME_ONLINE,
                ),
            )
        }
        return device
    }

    private suspend fun refreshKnownDevice(device: Device) {
        val healthConnector = registry.healthConnector(device)
        val health = healthConnector?.let {
            runCatching { it.health(LinkTarget(device.host, device.port)) }.getOrNull()
        }
        val latency = health?.latencyMs ?: networkProbe.tcpLatency(device.host, device.port, 500)
        val online = health?.reachable ?: (latency != null)
        deviceRepository.updateReachability(device.id, online, latency)
        if (online && !device.isOnline) {
            deviceRepository.recordEvent(
                DeviceEvent(deviceId = device.id, deviceName = device.name, type = DeviceEventType.CAME_ONLINE),
            )
            automations.dispatch(AutomationEvent(AutomationTriggerType.DEVICE_ONLINE, device))
        } else if (!online && device.isOnline) {
            deviceRepository.recordEvent(
                DeviceEvent(deviceId = device.id, deviceName = device.name, type = DeviceEventType.WENT_OFFLINE),
            )
            automations.dispatch(AutomationEvent(AutomationTriggerType.DEVICE_OFFLINE, device))
        }
    }

    private fun deviceIdFor(probe: ConnectorProbe, host: String, port: Int): String =
        "${probe.platform.name.lowercase()}:${probe.deviceId.ifBlank { "$host:$port" }}"

    private fun connectorIdFor(platform: Platform): String = when (platform) {
        Platform.ANDROID_TV -> "android-tv"
        Platform.PLAYSTATION -> "playstation"
        else -> "devicehub-link"
    }

    @Suppress("unused")
    private val clientId: String get() = identity.id
}
