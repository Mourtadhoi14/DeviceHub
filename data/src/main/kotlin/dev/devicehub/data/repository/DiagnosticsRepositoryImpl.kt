package dev.devicehub.data.repository

import dev.devicehub.core.di.IoDispatcher
import dev.devicehub.core.network.AndroidNetworkProbe
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceHealth
import dev.devicehub.domain.model.DiagnosticsReport
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.NetworkSnapshot
import dev.devicehub.domain.model.SubnetProbe
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DiagnosticsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@Singleton
class DiagnosticsRepositoryImpl @Inject constructor(
    private val networkProbe: AndroidNetworkProbe,
    private val devices: DeviceRepository,
    private val registry: DeviceConnectorRegistry,
    @IoDispatcher private val io: CoroutineDispatcher,
) : DiagnosticsRepository {

    override suspend fun networkSnapshot(): NetworkSnapshot = withContext(io) {
        val snapshot = networkProbe.snapshot()
        snapshot.copy(gatewayLatencyMs = networkProbe.gatewayLatency(snapshot.gatewayAddress))
    }

    override suspend fun scanSubnet(onProbe: (SubnetProbe) -> Unit): List<SubnetProbe> = withContext(io) {
        val snapshot = networkProbe.snapshot()
        val subnet = snapshot.scannedSubnet ?: return@withContext emptyList()
        val semaphore = Semaphore(32)
        val results = (1..254).map { suffix ->
            async {
                semaphore.withPermit {
                    val host = "$subnet.$suffix"
                    val latency = PROBE_PORTS.firstNotNullOfOrNull { port ->
                        networkProbe.tcpLatency(host, port, PROBE_TIMEOUT_MS)?.let { port to it }
                    }
                    if (latency == null) {
                        null
                    } else {
                        val openPorts = PROBE_PORTS.filter { port ->
                            port == latency.first || networkProbe.tcpLatency(host, port, PROBE_TIMEOUT_MS) != null
                        }
                        SubnetProbe(
                            address = host,
                            latencyMs = latency.second,
                            deviceHubAgent = LinkPort in openPorts,
                            openPorts = openPorts,
                        ).also(onProbe)
                    }
                }
            }
        }.awaitAll().filterNotNull()
        results.sortedWith(compareBy({ it.address.substringAfterLast('.').toInt() }, { it.address }))
    }

    override suspend fun healthOf(device: Device): DeviceHealth = withContext(io) {
        val connector = registry.healthConnector(device)
        if (connector != null) {
            val health = runCatching { connector.health(LinkTarget(device.host, device.port)) }.getOrNull()
            if (health != null) return@withContext health.copy(deviceId = device.id)
        }
        val latency = networkProbe.tcpLatency(device.host, device.port)
        devices.updateReachability(device.id, latency != null, latency)
        DeviceHealth(
            deviceId = device.id,
            reachable = latency != null,
            latencyMs = latency,
            error = if (latency == null) "Aucun service joignable sur ${device.address}" else null,
        )
    }

    override suspend fun runFullDiagnostics(onProbe: (SubnetProbe) -> Unit): DiagnosticsReport =
        withContext(io) {
            val startedAt = System.currentTimeMillis()
            val snapshot = networkSnapshot()
            val probes = scanSubnet(onProbe)
            val health = devices.observeDevices().first().map { healthOf(it) }
            devices.recordEvent(
                dev.devicehub.domain.model.DeviceEvent(
                    deviceId = null,
                    deviceName = "Réseau local",
                    type = dev.devicehub.domain.model.DeviceEventType.DIAGNOSTIC_RUN,
                    detail = "${probes.size} hôtes actifs, ${health.count { it.reachable }} appareils joignables",
                ),
            )
            DiagnosticsReport(
                snapshot = snapshot,
                probes = probes,
                deviceHealth = health,
                startedAt = startedAt,
                finishedAt = System.currentTimeMillis(),
            )
        }

    private companion object {
        const val LinkPort = 8787
        val PROBE_PORTS = listOf(LinkPort, 6467, 997, 22, 445)
        const val PROBE_TIMEOUT_MS = 220
    }
}
