package dev.devicehub.link

import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.Platform
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * DeviceHub Link v1 — a small JSON/HTTP protocol spoken by the DeviceHub app and by companion
 * agents (desktop, headless). All endpoints are local-network only.
 *
 * Transport: HTTP/1.1 on the LAN. TLS is *not* part of v1 — see docs/LIMITATIONS.md.
 * Authentication: pairing handshake with a PIN displayed on the receiving device, then a
 * 256-bit bearer token. The receiver stores only a SHA-256 digest of the token.
 */
object LinkContract {
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_PORT = 8787
    const val MDNS_SERVICE_TYPE = "_devicehub._tcp."
    const val UDP_BEACON_PORT = 47894
    const val BEACON_MAGIC = "DEVICEHUB1"

    const val PATH_INFO = "/dh/v1/info"
    const val PATH_HEALTH = "/dh/v1/health"
    const val PATH_PAIR_REQUEST = "/dh/v1/pair/request"
    const val PATH_PAIR_CONFIRM = "/dh/v1/pair/confirm"
    const val PATH_REMOTE = "/dh/v1/remote"
    const val PATH_FILES = "/dh/v1/files"

    const val HEADER_AUTH = "Authorization"
    const val AUTH_SCHEME = "Bearer"

    const val MAX_UPLOAD_BYTES = 512L * 1024 * 1024
}

val LinkJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class LinkInfo(
    val id: String,
    val name: String,
    val platform: String,
    val protocol: Int = LinkContract.PROTOCOL_VERSION,
    val capabilities: List<String> = emptyList(),
    val model: String? = null,
    val firmware: String? = null,
) {
    val platformEnum: Platform get() = Platform.fromWire(platform)
    val capabilitySet: Set<DeviceCapability> get() = capabilities.mapNotNull { it.toCapability() }.toSet()
}

@Serializable
data class LinkPairRequest(
    val clientId: String,
    val clientName: String,
)

@Serializable
data class LinkPairChallenge(
    val pairingId: String,
    val pinLength: Int,
    val expiresInSeconds: Int,
)

@Serializable
data class LinkPairConfirm(
    val pairingId: String,
    val pin: String,
    val clientId: String,
    val clientName: String,
)

@Serializable
data class LinkPairResult(
    val deviceId: String,
    val token: String,
    val capabilities: List<String> = emptyList(),
)

@Serializable
data class LinkRemoteKey(
    val key: String,
)

@Serializable
data class LinkHealth(
    val status: String = "ok",
    val deviceId: String,
    val uptimeSeconds: Long,
    val filesReceived: Int = 0,
)

@Serializable
data class LinkAck(
    val ok: Boolean = true,
    val message: String? = null,
    val fileName: String? = null,
    val bytes: Long = 0,
)

@Serializable
data class LinkError(
    val error: String,
    val message: String? = null,
)

fun String.toCapability(): DeviceCapability? = when (trim().lowercase()) {
    "remote", "remote_control", "remote-control" -> DeviceCapability.REMOTE_CONTROL
    "files", "file_transfer", "transfer" -> DeviceCapability.FILE_TRANSFER
    "health" -> DeviceCapability.HEALTH_CHECK
    else -> null
}

fun DeviceCapability.toWire(): String = when (this) {
    DeviceCapability.REMOTE_CONTROL -> "remote"
    DeviceCapability.FILE_TRANSFER -> "files"
    DeviceCapability.HEALTH_CHECK -> "health"
}
