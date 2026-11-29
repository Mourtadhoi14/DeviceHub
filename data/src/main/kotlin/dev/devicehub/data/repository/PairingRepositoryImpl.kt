package dev.devicehub.data.repository

import dev.devicehub.core.di.IoDispatcher
import dev.devicehub.core.identity.DeviceIdentity
import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.DeviceEventType
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.PairingChallenge
import dev.devicehub.domain.model.PairingState
import dev.devicehub.domain.model.Reachability
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DeviceTokenStore
import dev.devicehub.domain.repository.PairingRepository
import dev.devicehub.domain.security.PairingTokens
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class PairingRepositoryImpl @Inject constructor(
    private val devices: DeviceRepository,
    private val registry: DeviceConnectorRegistry,
    private val tokenStore: DeviceTokenStore,
    private val identity: DeviceIdentity,
    @IoDispatcher private val io: CoroutineDispatcher,
) : PairingRepository {

    override suspend fun requestPairing(deviceId: String): Result<PairingChallenge> = withContext(io) {
        runCatching {
            val device = devices.getDevice(deviceId) ?: error("Appareil inconnu.")
            val connector = registry.pairingConnector(device)
                ?: throw ConnectorError.Unsupported(
                    "Le connecteur ${device.connectorId} n'implémente pas l'appairage DeviceHub.",
                )
            val target = LinkTarget(device.host, device.port)
            val challenge = connector.requestPairing(target, identity.id, identity.displayName)
            devices.setPairing(device.id, PairingState.PAIRING, device.capabilities)
            devices.recordEvent(
                DeviceEvent(
                    deviceId = device.id,
                    deviceName = device.name,
                    type = DeviceEventType.PAIRING_REJECTED,
                    detail = "Demande d'appairage envoyée — PIN à saisir",
                ),
            )
            challenge
        }
    }

    override suspend fun confirmPairing(
        deviceId: String,
        pairingId: String,
        pin: String,
    ): Result<Device> = withContext(io) {
        runCatching {
            val device = devices.getDevice(deviceId) ?: error("Appareil inconnu.")
            val connector = registry.pairingConnector(device)
                ?: throw ConnectorError.Unsupported("Appairage non pris en charge pour cet appareil.")
            val result = connector.confirmPairing(
                target = LinkTarget(device.host, device.port),
                pairingId = pairingId,
                pin = pin,
                clientId = identity.id,
                clientName = identity.displayName,
            )
            tokenStore.putToken(
                deviceId = device.id,
                token = result.token,
                expiresAt = System.currentTimeMillis() + PairingTokens.TOKEN_TTL_MS,
            )
            val capabilities = if (result.capabilities.isNotEmpty()) {
                result.capabilities
            } else {
                device.capabilities
            }
            devices.setPairing(device.id, PairingState.PAIRED, capabilities)
            devices.updateReachability(device.id, online = true, latencyMs = device.lastLatencyMs)
            devices.recordEvent(
                DeviceEvent(
                    deviceId = device.id,
                    deviceName = device.name,
                    type = DeviceEventType.PAIRED,
                    detail = "Jeton d'appairage enregistré dans le Keystore",
                ),
            )
            devices.getDevice(device.id) ?: device.copy(
                pairingState = PairingState.PAIRED,
                capabilities = capabilities,
                reachability = Reachability.ONLINE,
            )
        }
    }

    override suspend fun unpair(deviceId: String) = withContext(io) {
        tokenStore.remove(deviceId)
        val device = devices.getDevice(deviceId)
        if (device != null) {
            devices.setPairing(deviceId, PairingState.UNPAIRED, device.capabilities)
            devices.recordEvent(
                DeviceEvent(
                    deviceId = deviceId,
                    deviceName = device.name,
                    type = DeviceEventType.UNPAIRED,
                ),
            )
        }
    }

    override suspend fun hasToken(deviceId: String): Boolean = tokenStore.tokenFor(deviceId) != null
}
