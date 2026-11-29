package dev.devicehub.domain.usecase

import dev.devicehub.domain.discovery.DiscoveryState
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DiscoveryRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class ObserveDiscoveryStateUseCase @Inject constructor(private val repository: DiscoveryRepository) {
    operator fun invoke(): StateFlow<DiscoveryState> = repository.state
}

class StartDiscoveryUseCase @Inject constructor(private val repository: DiscoveryRepository) {
    suspend operator fun invoke(): Result<Unit> = runCatching { repository.startListening() }
}

class StopDiscoveryUseCase @Inject constructor(private val repository: DiscoveryRepository) {
    suspend operator fun invoke(): Result<Unit> = runCatching { repository.stopListening() }
}

class ScanNetworkUseCase @Inject constructor(private val repository: DiscoveryRepository) {
    suspend operator fun invoke(): Result<List<Device>> = runCatching { repository.scanNow() }
}

/**
 * Adds a device by address. The address must answer the DeviceHub Link probe before it is
 * persisted — DeviceHub never stores an endpoint it could not verify.
 */
class AddDeviceByAddressUseCase @Inject constructor(
    private val discoveryRepository: DiscoveryRepository,
    private val deviceRepository: DeviceRepository,
) {
    suspend operator fun invoke(host: String, port: Int): Result<Device> = runCatching {
        val normalizedHost = host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        require(normalizedHost.isNotEmpty()) { "Adresse vide." }
        require(port in 1..65535) { "Port invalide." }
        val probe = discoveryRepository.probeHost(normalizedHost, port).getOrThrow()
        val device = Device(
            id = "${probe.deviceId}@$normalizedHost:$port",
            name = probe.name,
            host = normalizedHost,
            port = port,
            platform = probe.platform,
            connectorId = "devicehub-link",
            category = dev.devicehub.domain.model.DeviceCategory.defaultFor(probe.platform),
            capabilities = probe.capabilities,
            model = probe.model,
            firmware = probe.firmware,
            lastSeenAt = System.currentTimeMillis(),
            reachability = dev.devicehub.domain.model.Reachability.ONLINE,
        )
        deviceRepository.saveDevice(device)
        device
    }
}

class ObserveDiscoveredEndpointsUseCase @Inject constructor(private val repository: DiscoveryRepository) {
    fun endpoints(): Flow<List<dev.devicehub.domain.discovery.DiscoveredEndpoint>> = repository.observeDiscovered()
}
