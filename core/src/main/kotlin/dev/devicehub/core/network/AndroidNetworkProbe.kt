package dev.devicehub.core.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.devicehub.domain.model.NetworkInterfaceInfo
import dev.devicehub.domain.model.NetworkSnapshot
import dev.devicehub.domain.model.NetworkType
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class AndroidNetworkProbe @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun snapshot(): NetworkSnapshot {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val linkProperties = manager?.activeNetwork?.let { manager.getLinkProperties(it) }
        val ipv4Link = linkProperties?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        val gateway = linkProperties?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress

        val interfaces = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp }
                .map { nic ->
                    NetworkInterfaceInfo(
                        name = nic.name,
                        isUp = nic.isUp,
                        isLoopback = nic.isLoopback,
                        type = classify(nic),
                        ipv4Addresses = nic.inetAddresses.toList()
                            .filterIsInstance<Inet4Address>()
                            .mapNotNull { it.hostAddress },
                    )
                }
                .filter { it.ipv4Addresses.isNotEmpty() || it.type != NetworkType.OTHER }
        }.getOrDefault(emptyList())

        val ssid = currentSsid()

        return NetworkSnapshot(
            interfaces = interfaces,
            primaryIpv4 = ipv4Link?.address?.hostAddress,
            subnetPrefixLength = ipv4Link?.prefixLength,
            gatewayAddress = gateway,
            gatewayLatencyMs = null,
            wifiSsid = ssid,
        )
    }

    suspend fun gatewayLatency(gateway: String?): Long? = withContext(Dispatchers.IO) {
        val target = gateway ?: return@withContext null
        runCatching {
            val address = InetAddress.getByName(target)
            val started = System.currentTimeMillis()
            if (address.isReachable(800)) {
                System.currentTimeMillis() - started
            } else {
                // Many Android builds cannot send ICMP without root; fall back to a TCP probe.
                tcpConnect(address.hostAddress ?: target, 80, 500)
                    ?: tcpConnect(address.hostAddress ?: target, 443, 500)
            }
        }.getOrNull()
    }

    suspend fun tcpLatency(host: String, port: Int, timeoutMs: Int = 900): Long? =
        withContext(Dispatchers.IO) { tcpConnect(host, port, timeoutMs) }

    private fun tcpConnect(host: String, port: Int, timeoutMs: Int): Long? = try {
        val started = System.currentTimeMillis()
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            System.currentTimeMillis() - started
        }
    } catch (io: IOException) {
        null
    } catch (security: SecurityException) {
        null
    }

    private fun classify(nic: NetworkInterface): NetworkType {
        val name = nic.name.lowercase()
        return when {
            name.startsWith("wlan") -> NetworkType.WIFI
            name.startsWith("eth") -> NetworkType.ETHERNET
            name.startsWith("rmnet") || name.startsWith("ccmni") -> NetworkType.CELLULAR
            name.startsWith("tun") || name.startsWith("ppp") -> NetworkType.VPN
            nic.isLoopback -> NetworkType.OTHER
            else -> NetworkType.OTHER
        }
    }

    private fun currentSsid(): String? {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        return runCatching {
            val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION")
            wifi?.connectionInfo?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        }.getOrNull()
    }
}
