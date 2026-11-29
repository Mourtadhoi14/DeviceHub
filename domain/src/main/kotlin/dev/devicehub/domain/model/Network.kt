package dev.devicehub.domain.model

import kotlinx.serialization.Serializable

enum class NetworkType {
    WIFI,
    ETHERNET,
    CELLULAR,
    VPN,
    OTHER,
}

data class NetworkInterfaceInfo(
    val name: String,
    val isUp: Boolean,
    val isLoopback: Boolean,
    val type: NetworkType,
    val ipv4Addresses: List<String>,
)

data class NetworkSnapshot(
    val interfaces: List<NetworkInterfaceInfo>,
    val primaryIpv4: String?,
    val subnetPrefixLength: Int?,
    val gatewayAddress: String?,
    val gatewayLatencyMs: Long?,
    val wifiSsid: String?,
    val capturedAt: Long = System.currentTimeMillis(),
) {
    val scannedSubnet: String?
        get() {
            val ip = primaryIpv4 ?: return null
            val prefix = subnetPrefixLength ?: return null
            if (prefix < 8 || prefix > 30) return null
            val parts = ip.split('.')
            if (parts.size != 4) return null
            val octets = parts.map { it.toIntOrNull() ?: return null }
            if (octets.any { it < 0 || it > 255 }) return null
            return "${octets[0]}.${octets[1]}.${octets[2]}"
        }
}

data class SubnetProbe(
    val address: String,
    val latencyMs: Long?,
    val deviceHubAgent: Boolean,
    val openPorts: List<Int> = emptyList(),
)

data class DiagnosticsReport(
    val snapshot: NetworkSnapshot,
    val probes: List<SubnetProbe>,
    val deviceHealth: List<DeviceHealth>,
    val startedAt: Long,
    val finishedAt: Long,
) {
    val durationMs: Long get() = finishedAt - startedAt
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val discoveryEnabled: Boolean = true,
    val companionServerEnabled: Boolean = false,
    val companionServerPort: Int = 8787,
    val retainHistoryDays: Int = 30,
    val autoConnectToPairedDevices: Boolean = true,
    val diagnosticsIntervalSeconds: Int = 120,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class SettingsDefaults(
    val port: Int = 8787,
)
