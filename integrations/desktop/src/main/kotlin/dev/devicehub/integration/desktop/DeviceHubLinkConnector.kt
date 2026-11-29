package dev.devicehub.integration.desktop

import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.connector.DeviceConnector
import dev.devicehub.domain.connector.FileTransferConnector
import dev.devicehub.domain.connector.HealthConnector
import dev.devicehub.domain.connector.PairingConnector
import dev.devicehub.domain.connector.RemoteControlConnector
import dev.devicehub.domain.model.ConnectorProbe
import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceHealth
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.PairingChallenge
import dev.devicehub.domain.model.PairingResult
import dev.devicehub.domain.model.Platform
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import dev.devicehub.link.LinkHttpClient
import kotlinx.coroutines.flow.Flow

/**
 * Connector for machines running the DeviceHub companion agent — the Windows, Linux and
 * Android companion implementations. This is the only connector with the full capability set,
 * because it is the only protocol DeviceHub fully implements on both ends.
 */
class DeviceHubLinkConnector(
    private val client: LinkHttpClient = LinkHttpClient(),
) : DeviceConnector, PairingConnector, RemoteControlConnector, FileTransferConnector, HealthConnector {

    override val id: String = CONNECTOR_ID
    override val displayName: String = "DeviceHub Link"
    override val supportedPlatforms: Set<Platform> =
        setOf(Platform.WINDOWS, Platform.LINUX, Platform.ANDROID)

    override suspend fun probe(host: String, port: Int): ConnectorProbe {
        val info = client.info(LinkTarget(host, port))
        if (info.protocol != dev.devicehub.link.LinkContract.PROTOCOL_VERSION) {
            throw ConnectorError.Protocol("version de protocole ${info.protocol} non gérée")
        }
        return ConnectorProbe(
            deviceId = info.id,
            name = info.name,
            platform = info.platformEnum,
            port = port,
            capabilities = info.capabilitySet,
            model = info.model,
            firmware = info.firmware,
        )
    }

    override suspend fun requestPairing(
        target: LinkTarget,
        clientId: String,
        clientName: String,
    ): PairingChallenge = client.requestPairing(target, clientId, clientName)

    override suspend fun confirmPairing(
        target: LinkTarget,
        pairingId: String,
        pin: String,
        clientId: String,
        clientName: String,
    ): PairingResult = client.confirmPairing(target, pairingId, pin, clientId, clientName)

    override suspend fun sendKey(target: LinkTarget, token: String, key: RemoteKey) {
        client.sendKey(target, token, key)
    }

    override fun upload(
        target: LinkTarget,
        token: String,
        payload: TransferPayload,
    ): Flow<TransferState> = client.upload(target, token, payload)

    override suspend fun health(target: LinkTarget): DeviceHealth {
        val health = client.health(target)
        return health
    }

    companion object {
        const val CONNECTOR_ID = "devicehub-link"
        val ADVERTISED: Set<DeviceCapability> = setOf(
            DeviceCapability.REMOTE_CONTROL,
            DeviceCapability.FILE_TRANSFER,
            DeviceCapability.HEALTH_CHECK,
        )
    }
}
