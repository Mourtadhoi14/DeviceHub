package dev.devicehub.integration.playstation

import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.connector.DeviceConnector
import dev.devicehub.domain.connector.HealthConnector
import dev.devicehub.domain.connector.LimitationAware
import dev.devicehub.domain.discovery.DiscoveredEndpoint
import dev.devicehub.domain.discovery.LanDiscoverySource
import dev.devicehub.domain.model.ConnectorProbe
import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceHealth
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.Platform
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * PlayStation 4 support is intentionally read-only in this MVP.
 *
 * Discovery is real: PS4 consoles answer the official device-discovery UDP probe on port 987
 * (`SRCH * HTTP/1.1`, ST `urn:schemas-upnp-org:device:PS4:1`) with a text response containing
 * host-id, host-name, host-type and host-request-port. Status/identity is read from the console's
 * HTTP endpoint on that port.
 *
 * Remote control is *not* implemented: it requires the proprietary second-screen credential
 * exchange (account login, user credential, AES-encrypted DDP frames). Claiming it works would
 * be dishonest, so this connector advertises zero control capabilities.
 */
class PlayStationConnector : DeviceConnector, HealthConnector, LimitationAware {

    override val id: String = CONNECTOR_ID
    override val displayName: String = "PlayStation 4 (détection)"
    override val supportedPlatforms: Set<Platform> = setOf(Platform.PLAYSTATION)

    override val limitation: String =
        "Télécommande PS4 non disponible : elle nécessite l'échange d'identifiants PSN et le " +
            "protocole DDP chiffré, hors périmètre du MVP. DeviceHub fournit la détection et l'état."

    override suspend fun probe(host: String, port: Int): ConnectorProbe = withContext(Dispatchers.IO) {
        val status = fetchStatus(host, if (port > 0) port else DISCOVERY_PORT)
            ?: throw ConnectorError.Unreachable("aucune réponse HTTP de la console sur $host")
        ConnectorProbe(
            deviceId = status.hostId.ifBlank { "ps4:$host" },
            name = status.hostName.ifBlank { "PlayStation 4" },
            platform = Platform.PLAYSTATION,
            port = if (status.hostRequestPort > 0) status.hostRequestPort else DISCOVERY_PORT,
            capabilities = setOf(DeviceCapability.HEALTH_CHECK),
            model = status.hostType.ifBlank { "PS4" },
            firmware = status.version.ifBlank { null },
        )
    }

    override suspend fun health(target: LinkTarget): DeviceHealth = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val status = fetchStatus(target.host, target.port)
        DeviceHealth(
            deviceId = "",
            reachable = status != null,
            latencyMs = if (status != null) System.currentTimeMillis() - started else null,
            error = if (status == null) "Console injoignable" else null,
        )
    }

    private fun fetchStatus(host: String, port: Int): Ps4Status? = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS
            val request = "GET / HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().write(request.toByteArray())
            socket.getOutputStream().flush()
            val body = socket.getInputStream().bufferedReader().readText()
            parseStatus(body)
        }
    } catch (io: IOException) {
        null
    } catch (security: SecurityException) {
        null
    }

    companion object {
        const val CONNECTOR_ID = "playstation"
        const val DISCOVERY_PORT = 997
        const val DISCOVERY_UDP_PORT = 987
        private const val TIMEOUT_MS = 1500

        /** Parses the XML status payload returned by PS4 consoles (tolerant regex parsing). */
        fun parseStatus(raw: String): Ps4Status {
            fun tag(name: String): String =
                Regex("<$name[^>]*>([^<]*)</$name>", RegexOption.IGNORE_CASE)
                    .find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val code = Regex("<status[^>]*code=\"(\\d+)\"").find(raw)?.groupValues?.getOrNull(1)
            return Ps4Status(
                hostId = tag("host-id"),
                hostName = tag("host-name"),
                hostType = tag("host-type"),
                hostRequestPort = tag("host-request-port").toIntOrNull() ?: 0,
                version = tag("version"),
                statusCode = code?.toIntOrNull(),
            )
        }
    }
}

data class Ps4Status(
    val hostId: String,
    val hostName: String,
    val hostType: String,
    val hostRequestPort: Int,
    val version: String,
    val statusCode: Int?,
) {
    val isOk: Boolean get() = statusCode == null || statusCode == 200
}

/**
 * UDP discovery for PlayStation consoles. Sends the documented probe and collects replies for
 * [windowMs]; it is a passive observation source, it does not authorize anything.
 */
class PlayStationDiscoverySource(
    private val windowMs: Long = 2500,
) : LanDiscoverySource {
    override val id: String = "playstation-ssdp"
    override val displayName: String = "Découverte PlayStation (UDP 987)"

    override fun discover(): Flow<DiscoveredEndpoint> = flow {
        val socket = DatagramSocket()
        socket.broadcast = true
        socket.soTimeout = 400
        try {
            val payload = (
                "SRCH * HTTP/1.1\r\n" +
                    "device-discovery-protocol-version:00030010\r\n" +
                    "ST:urn:schemas-upnp-org:device:PS4:1\r\n" +
                    "MAN:\"ssdp:discover\"\r\n" +
                    "MX:2\r\n\r\n"
                ).toByteArray()
            val addresses = broadcastAddresses() + InetAddress.getByName("255.255.255.255")
            addresses.distinct().forEach { address ->
                runCatching {
                    socket.send(DatagramPacket(payload, payload.size, address, PlayStationConnector.DISCOVERY_UDP_PORT))
                }
            }

            val deadline = System.currentTimeMillis() + windowMs
            val seen = mutableSetOf<String>()
            val buffer = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (timeout: SocketTimeoutException) {
                    continue
                }
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                val host = packet.address.hostAddress ?: continue
                if (!seen.add(host)) continue
                val hostId = Regex("host-id:([^\\r\\n]+)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val hostName = Regex("host-name:([^\\r\\n]+)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val hostType = Regex("host-type:([^\\r\\n]+)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val port = Regex("host-request-port:([0-9]+)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: PlayStationConnector.DISCOVERY_PORT
                emit(
                    DiscoveredEndpoint(
                        serviceName = hostName.ifBlank { "PlayStation 4" },
                        host = host,
                        port = port,
                        platformHint = Platform.PLAYSTATION,
                        connectorId = PlayStationConnector.CONNECTOR_ID,
                        sourceId = id,
                        attributes = buildMap {
                            if (hostId.isNotBlank()) put("hostId", hostId)
                            if (hostType.isNotBlank()) put("hostType", hostType)
                        },
                    ),
                )
            }
        } finally {
            socket.close()
        }
    }.flowOn(Dispatchers.IO)

    private fun broadcastAddresses(): List<InetAddress> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && it.supportsMulticast() }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.broadcast }
    }.getOrDefault(emptyList())
}
