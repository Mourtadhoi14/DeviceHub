package dev.devicehub.core.discovery

import dev.devicehub.domain.discovery.DiscoveredEndpoint
import dev.devicehub.domain.discovery.LanDiscoverySource
import dev.devicehub.domain.model.Platform
import dev.devicehub.link.LinkContract
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import android.util.Log
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Listens for DeviceHub Link UDP beacons. Headless agents (the Node reference agent, future
 * native services) broadcast a small JSON envelope on port 47894 every few seconds. This is a
 * passive listener: nothing is connected to until the user acts.
 */
class UdpBeaconSource @Inject constructor() : LanDiscoverySource {

    override val id: String = "udp-beacon"
    override val displayName: String = "Balises DeviceHub (UDP ${LinkContract.UDP_BEACON_PORT})"

    private val json = Json { ignoreUnknownKeys = true }

    override fun discover(): Flow<DiscoveredEndpoint> = flow {
        val socket = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(LinkContract.UDP_BEACON_PORT))
                soTimeout = 1_000
            }
        } catch (exception: Exception) {
            Log.w("DeviceHubUdp", "Écoute des balises impossible : ${exception.message}")
            return@flow
        }

        try {
            val buffer = ByteArray(2048)
            while (true) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (timeout: SocketTimeoutException) {
                    continue
                } catch (closed: java.net.SocketException) {
                    // Socket closed while the flow was being cancelled.
                    return@flow
                }
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                val beacon = runCatching { json.decodeFromString<Beacon>(text) }.getOrNull() ?: continue
                if (beacon.magic != LinkContract.BEACON_MAGIC) continue
                val host = packet.address?.hostAddress ?: continue
                emit(
                    DiscoveredEndpoint(
                        serviceName = beacon.name.ifBlank { host },
                        host = host,
                        port = beacon.port,
                        platformHint = Platform.fromWire(beacon.platform),
                        connectorId = "devicehub-link",
                        sourceId = id,
                        attributes = buildMap {
                            put("deviceId", beacon.id)
                            put("platform", beacon.platform)
                            if (beacon.capabilities.isNotEmpty()) {
                                put("capabilities", beacon.capabilities.joinToString(","))
                            }
                        },
                    ),
                )
            }
        } finally {
            socket.close()
        }
    }.flowOn(Dispatchers.IO)

    @Serializable
    private data class Beacon(
        val magic: String = "",
        val id: String = "",
        val name: String = "",
        val platform: String = "linux",
        val port: Int = LinkContract.DEFAULT_PORT,
        val capabilities: List<String> = emptyList(),
    )
}
