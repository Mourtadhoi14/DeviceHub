package dev.devicehub.integration.androidtv

import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.connector.DeviceConnector
import dev.devicehub.domain.connector.HealthConnector
import dev.devicehub.domain.connector.LimitationAware
import dev.devicehub.domain.model.ConnectorProbe
import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceHealth
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.Platform
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android TV is discovered over mDNS (`_androidtvremote2._tcp`), and this connector performs a
 * real TCP reachability probe of the remote-control ports. It deliberately does **not** claim
 * remote-control support: the Android TV Remote protocol v2 requires a TLS + protobuf pairing
 * handshake that this MVP does not implement. The UI explains this instead of pretending.
 */
class AndroidTvConnector : DeviceConnector, HealthConnector, LimitationAware {

    override val id: String = CONNECTOR_ID
    override val displayName: String = "Android TV (diagnostic)"
    override val supportedPlatforms: Set<Platform> = setOf(Platform.ANDROID_TV)

    override val limitation: String =
        "Télécommande Android TV non disponible : le protocole Google TV exige un appairage " +
            "TLS + protobuf non implémenté. Seule la détection et la latence réseau sont fournies."

    override suspend fun probe(host: String, port: Int): ConnectorProbe = withContext(Dispatchers.IO) {
        val reachable = probePort(host, PAIRING_PORT) || probePort(host, port)
        if (!reachable) {
            throw ConnectorError.Unreachable("aucun port Android TV ouvert sur $host")
        }
        ConnectorProbe(
            deviceId = "androidtv:$host",
            name = host,
            platform = Platform.ANDROID_TV,
            port = port,
            capabilities = setOf(DeviceCapability.HEALTH_CHECK),
        )
    }

    override suspend fun health(target: LinkTarget): DeviceHealth = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val open = probePort(target.host, PAIRING_PORT) || probePort(target.host, target.port)
        val elapsed = System.currentTimeMillis() - started
        DeviceHealth(
            deviceId = "",
            reachable = open,
            latencyMs = if (open) elapsed else null,
            error = if (open) null else "Aucun port de télécommande accessible",
        )
    }

    private fun probePort(host: String, port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            true
        }
    } catch (io: IOException) {
        false
    } catch (security: SecurityException) {
        false
    }

    companion object {
        const val CONNECTOR_ID = "android-tv"
        const val PAIRING_PORT = 6467
        private const val TIMEOUT_MS = 1200
    }
}
