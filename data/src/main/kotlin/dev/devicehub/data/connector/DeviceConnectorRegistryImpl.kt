package dev.devicehub.data.connector

import dev.devicehub.domain.connector.DeviceConnector
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.connector.FileTransferConnector
import dev.devicehub.domain.connector.HealthConnector
import dev.devicehub.domain.connector.PairingConnector
import dev.devicehub.domain.connector.RemoteControlConnector
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.Platform
import dev.devicehub.integration.androidtv.AndroidTvConnector
import dev.devicehub.integration.desktop.DeviceHubLinkConnector
import dev.devicehub.integration.playstation.PlayStationConnector
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Connector selection is explicit per platform. Unknown platforms fall back to the connector
 * the discovery source advertised, never to "try everything".
 */
@Singleton
class DeviceConnectorRegistryImpl @Inject constructor(
    private val linkConnector: DeviceHubLinkConnector,
    private val androidTvConnector: AndroidTvConnector,
    private val playStationConnector: PlayStationConnector,
) : DeviceConnectorRegistry {

    private val connectors: List<DeviceConnector> =
        listOf(linkConnector, androidTvConnector, playStationConnector)

    override fun all(): List<DeviceConnector> = connectors

    override fun byId(id: String): DeviceConnector? = connectors.firstOrNull { it.id == id }

    override fun forDevice(device: Device): DeviceConnector? = when (device.platform) {
        Platform.ANDROID, Platform.WINDOWS, Platform.LINUX -> linkConnector
        Platform.ANDROID_TV -> androidTvConnector
        Platform.PLAYSTATION -> playStationConnector
        Platform.UNKNOWN -> byId(device.connectorId)
    }

    override fun pairingConnector(device: Device): PairingConnector? =
        forDevice(device) as? PairingConnector

    override fun remoteConnector(device: Device): RemoteControlConnector? =
        forDevice(device) as? RemoteControlConnector

    override fun transferConnector(device: Device): FileTransferConnector? =
        forDevice(device) as? FileTransferConnector

    override fun healthConnector(device: Device): HealthConnector? =
        forDevice(device) as? HealthConnector
}
