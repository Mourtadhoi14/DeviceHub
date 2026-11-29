package dev.devicehub.domain.model

/**
 * Platform family of a device. The platform drives which connector is offered for it.
 */
enum class Platform {
    ANDROID,
    ANDROID_TV,
    WINDOWS,
    LINUX,
    PLAYSTATION,
    UNKNOWN,
    ;

    companion object {
        fun fromWire(value: String?): Platform = when (value?.lowercase()) {
            "android" -> ANDROID
            "android_tv", "androidtv", "googletv" -> ANDROID_TV
            "windows", "win32", "win64" -> WINDOWS
            "linux", "darwin", "macos" -> LINUX
            "playstation", "ps4", "ps5" -> PLAYSTATION
            else -> UNKNOWN
        }
    }
}

enum class DeviceCategory {
    COMPUTER,
    TV,
    CONSOLE,
    PHONE,
    SERVER,
    OTHER,
    ;

    companion object {
        fun defaultFor(platform: Platform): DeviceCategory = when (platform) {
            Platform.ANDROID -> PHONE
            Platform.ANDROID_TV -> TV
            Platform.WINDOWS, Platform.LINUX -> COMPUTER
            Platform.PLAYSTATION -> CONSOLE
            Platform.UNKNOWN -> OTHER
        }
    }
}

/**
 * Capabilities are only ever granted by the remote device, never inferred by DeviceHub.
 * A discovered Android TV is *not* remotely controllable until a connector actually supports it.
 */
enum class DeviceCapability {
    REMOTE_CONTROL,
    FILE_TRANSFER,
    HEALTH_CHECK,
}

enum class PairingState {
    /** Discovered, identity known, no trust established. */
    UNPAIRED,

    /** A pairing challenge is pending user approval on the remote device. */
    PAIRING,

    /** Token exchange completed; the device may be controlled. */
    PAIRED,

    /** Pairing was rejected or the token was revoked. */
    REJECTED,
}

enum class Reachability {
    ONLINE,
    OFFLINE,
    UNKNOWN,
}

/**
 * A device known to DeviceHub. [id] is stable across sessions and is derived from the
 * connector id plus the identity advertised by the device.
 */
data class Device(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val platform: Platform,
    val connectorId: String,
    val category: DeviceCategory = DeviceCategory.defaultFor(platform),
    val isFavorite: Boolean = false,
    val pairingState: PairingState = PairingState.UNPAIRED,
    val capabilities: Set<DeviceCapability> = emptySet(),
    val reachability: Reachability = Reachability.UNKNOWN,
    val lastSeenAt: Long = 0L,
    val lastLatencyMs: Long? = null,
    val model: String? = null,
    val firmware: String? = null,
) {
    val isPaired: Boolean get() = pairingState == PairingState.PAIRED
    val isOnline: Boolean get() = reachability == Reachability.ONLINE

    /** Only explicitly paired devices expose their remote/transfer capabilities. */
    val effectiveCapabilities: Set<DeviceCapability>
        get() = if (isPaired) capabilities else emptySet()

    fun can(capability: DeviceCapability): Boolean = capability in effectiveCapabilities

    val address: String get() = "$host:$port"
}

enum class DeviceEventType {
    DISCOVERED,
    PAIRED,
    PAIRING_REJECTED,
    UNPAIRED,
    CAME_ONLINE,
    WENT_OFFLINE,
    RENAMED,
    FAVORITED,
    UNFAVORITED,
    CATEGORY_CHANGED,
    COMMAND_SENT,
    FILE_SENT,
    FILE_RECEIVED,
    AUTOMATION_FIRED,
    DIAGNOSTIC_RUN,
    DELETED,
}

data class DeviceEvent(
    val id: Long = 0L,
    val deviceId: String?,
    val deviceName: String,
    val type: DeviceEventType,
    val detail: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
)

/** A capability probe result returned by a connector; never grants trust by itself. */
data class ConnectorProbe(
    val deviceId: String,
    val name: String,
    val platform: Platform,
    val port: Int,
    val capabilities: Set<DeviceCapability>,
    val model: String? = null,
    val firmware: String? = null,
)

data class DeviceHealth(
    val deviceId: String,
    val reachable: Boolean,
    val latencyMs: Long?,
    val checkedAt: Long = System.currentTimeMillis(),
    val error: String? = null,
)
