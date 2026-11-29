package dev.devicehub.domain.connector

import dev.devicehub.domain.model.ConnectorProbe
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceHealth
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.PairingChallenge
import dev.devicehub.domain.model.PairingResult
import dev.devicehub.domain.model.Platform
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import kotlinx.coroutines.flow.Flow

/** Failure modes a connector can report. Nothing here is a "fake success". */
sealed class ConnectorError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unreachable(detail: String) : ConnectorError("Appareil injoignable : $detail")
    class Unsupported(detail: String) : ConnectorError("Non pris en charge : $detail")
    class Unauthorized(detail: String = "Jeton d'appairage invalide ou expiré.") :
        ConnectorError("Non autorisé : $detail")

    class BadPin : ConnectorError("Code PIN refusé par l'appareil.")
    class Protocol(detail: String, cause: Throwable? = null) :
        ConnectorError("Réponse invalide du protocole DeviceHub : $detail", cause)

    class Rejected(detail: String) : ConnectorError("Refusé par l'appareil : $detail")
}

/**
 * Base connector contract. A connector owns one protocol family. It can only offer a capability
 * that the remote device actually advertises, and control is gated behind pairing at repository
 * level ([dev.devicehub.domain.model.Device.effectiveCapabilities]).
 */
interface DeviceConnector {
    val id: String
    val displayName: String
    val supportedPlatforms: Set<Platform>

    /** True when this connector can speak to a device discovered with [platform]. */
    fun supports(platform: Platform): Boolean = platform in supportedPlatforms

    /** Read-only identity + capability probe. Must not require prior pairing. */
    suspend fun probe(host: String, port: Int): ConnectorProbe
}

interface PairingConnector {
    /** Asks the device to display a PIN. It does not create trust yet. */
    suspend fun requestPairing(
        target: LinkTarget,
        clientId: String,
        clientName: String,
    ): PairingChallenge

    /** Sends the PIN the user read on the device; returns a bearer token on success. */
    suspend fun confirmPairing(
        target: LinkTarget,
        pairingId: String,
        pin: String,
        clientId: String,
        clientName: String,
    ): PairingResult
}

interface RemoteControlConnector {
    suspend fun sendKey(target: LinkTarget, token: String, key: RemoteKey)
}

interface FileTransferConnector {
    fun upload(
        target: LinkTarget,
        token: String,
        payload: TransferPayload,
    ): Flow<TransferState>
}

interface HealthConnector {
    suspend fun health(target: LinkTarget): DeviceHealth
}

/** Convenience view used by the UI to explain why a device cannot be controlled. */
data class ConnectorCapabilityInfo(
    val canPair: Boolean,
    val canRemote: Boolean,
    val canTransfer: Boolean,
    val canHealthCheck: Boolean,
    val knownLimitation: String? = null,
)

fun DeviceConnector.capabilityInfo(): ConnectorCapabilityInfo = ConnectorCapabilityInfo(
    canPair = this is PairingConnector,
    canRemote = this is RemoteControlConnector,
    canTransfer = this is FileTransferConnector,
    canHealthCheck = this is HealthConnector,
    knownLimitation = (this as? LimitationAware)?.limitation,
)

/** Implemented by connectors that can only perform a subset of the protocol. */
interface LimitationAware {
    val limitation: String?
}

interface DeviceConnectorRegistry {
    fun all(): List<DeviceConnector>
    fun byId(id: String): DeviceConnector?
    fun forDevice(device: Device): DeviceConnector?
    fun pairingConnector(device: Device): PairingConnector?
    fun remoteConnector(device: Device): RemoteControlConnector?
    fun transferConnector(device: Device): FileTransferConnector?
    fun healthConnector(device: Device): HealthConnector?
}

/** True when the connector advertises [capability] to the device. */
fun DeviceConnectorRegistry.supports(device: Device, capability: DeviceCapability): Boolean {
    val connector = forDevice(device) ?: return false
    return when (capability) {
        DeviceCapability.REMOTE_CONTROL -> connector is RemoteControlConnector
        DeviceCapability.FILE_TRANSFER -> connector is FileTransferConnector
        DeviceCapability.HEALTH_CHECK -> connector is HealthConnector
    }
}
