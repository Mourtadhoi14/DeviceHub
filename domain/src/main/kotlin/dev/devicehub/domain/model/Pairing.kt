package dev.devicehub.domain.model

/**
 * Pairing in DeviceHub is always explicit and always initiated from this app, but it must be
 * approved by a human using the remote device. The receiving side shows a PIN; the PIN is only
 * known to a person physically in front of that device.
 */
data class PairingChallenge(
    val pairingId: String,
    val pinLength: Int,
    val expiresInSeconds: Int,
)

data class PairingResult(
    val deviceId: String,
    val capabilities: Set<DeviceCapability>,
    /** Bearer secret. Consumed by the pairing repository and stored in the Keystore vault. */
    val token: String,
)

/** A link target is the address+tunnel description needed by a connector to reach a device. */
data class LinkTarget(
    val host: String,
    val port: Int,
)

enum class RemoteKey {
    UP,
    DOWN,
    LEFT,
    RIGHT,
    SELECT,
    BACK,
    HOME,
    MENU,
    PLAY_PAUSE,
    VOLUME_UP,
    VOLUME_DOWN,
    MUTE,
    POWER,
    NEXT,
    PREVIOUS,
    ;

    val wireName: String get() = name.lowercase()
}

/**
 * A file offered for transfer. The stream factory keeps the domain layer free of Android URIs
 * while still allowing large payloads to be streamed without loading them in memory.
 */
class TransferPayload(
    val displayName: String,
    val sizeBytes: Long,
    val contentType: String,
    private val streamFactory: () -> java.io.InputStream,
) {
    fun open(): java.io.InputStream = streamFactory()
}

sealed interface TransferState {
    data class InProgress(val bytesSent: Long, val totalBytes: Long) : TransferState {
        val fraction: Float
            get() = if (totalBytes <= 0L) 0f else (bytesSent.toFloat() / totalBytes).coerceIn(0f, 1f)
    }

    data class Completed(val bytesSent: Long) : TransferState
    data class Failed(val reason: String) : TransferState
}

data class ReceivedFile(
    val fileName: String,
    val sizeBytes: Long,
    val receivedAt: Long,
    val senderId: String?,
)
