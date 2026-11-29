package dev.devicehub.companion.agent

import dev.devicehub.link.LinkContract
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.serialization.Serializable

/**
 * Broadcasts the DeviceHub UDP discovery beacon while the companion server runs, so other
 * DeviceHub instances can find this device without typing its address.
 *
 * The beacon carries no secret: it only advertises identity, platform, port and capabilities.
 * Pairing still requires the PIN displayed on this device.
 */
class UdpBeaconBroadcaster(
    private val id: String,
    private val name: String,
    private val platform: String = "android",
    private val port: Int = LinkContract.DEFAULT_PORT,
    private val capabilities: List<String> = listOf("files", "health"),
    private val intervalMs: Long = 3_000,
) {
    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var worker: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val beacon = BeaconPayload(
            magic = LinkContract.BEACON_MAGIC,
            id = id,
            name = name,
            platform = platform,
            port = port,
            capabilities = capabilities,
        )
        val payload = BeaconPayload.json.encodeToString(BeaconPayload.serializer(), beacon).toByteArray()
        worker = thread(isDaemon = true, name = "devicehub-beacon") {
            val datagramSocket = try {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(0))
                }
            } catch (failure: Exception) {
                running.set(false)
                return@thread
            }
            socket = datagramSocket
            try {
                while (running.get()) {
                    for (address in broadcastTargets()) {
                        runCatching {
                            datagramSocket.send(DatagramPacket(payload, payload.size, address, LinkContract.UDP_BEACON_PORT))
                        }
                    }
                    Thread.sleep(intervalMs)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                datagramSocket.close()
            }
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        socket?.close()
        worker?.interrupt()
        worker = null
        socket = null
    }

    internal fun broadcastTargets(): List<InetAddress> = buildList {
        runCatching { add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { it.broadcast }
                .filterIsInstance<Inet4Address>()
                .forEach { add(it) }
        }
    }

    @Serializable
    internal data class BeaconPayload(
        val magic: String,
        val id: String,
        val name: String,
        val platform: String,
        val port: Int,
        val capabilities: List<String>,
    ) {
        companion object {
            val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        }
    }
}
