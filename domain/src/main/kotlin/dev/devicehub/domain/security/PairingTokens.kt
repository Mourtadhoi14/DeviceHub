package dev.devicehub.domain.security

import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.Serializable

/**
 * Pairing secrets used by the DeviceHub Link protocol.
 *
 * - The PIN is short, displayed on the receiving device and typed by the person pairing.
 * - The token is a 256-bit random bearer secret handed out once to the pairer.
 * - Only a SHA-256 digest of the token is stored by the receiving device.
 *
 * Token lifetime is a **local policy on both ends**; nothing about it travels on the wire, so
 * the protocol stays v1:
 *  - a token issued while pairing is valid for [TOKEN_TTL_MS] (30 days);
 *  - pairing the same client again rotates the secret: the receiver revokes the previous token,
 *    so a client has at most one usable token at a time;
 *  - the emitting app stops presenting its token [CLIENT_EXPIRY_MARGIN_MS] before the hard
 *    expiry so it can re-pair instead of being rejected mid-action.
 *
 * Revocation is local: the user clears the pairings on the receiving device.
 */
object PairingTokens {
    private val random = SecureRandom()

    const val PIN_LENGTH = 6
    const val TOKEN_BYTES = 32
    const val TOKEN_TTL_REFRESH_HINT_SECONDS = 3600

    /** Hard expiry enforced by the receiving device. */
    const val TOKEN_TTL_SECONDS = 30L * 24 * 3600
    const val TOKEN_TTL_MS = TOKEN_TTL_SECONDS * 1000

    /** The emitting app stops using a token this long before the receiver rejects it. */
    const val CLIENT_EXPIRY_MARGIN_MS = 3600_000L

    fun generatePin(length: Int = PIN_LENGTH): String {
        require(length in 4..10) { "PIN length out of range" }
        val digits = CharArray(length) { ('0' + random.nextInt(10)) }
        return String(digits)
    }

    fun generateToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return bytes.toHex()
    }

    fun generatePairingId(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.toHex()
    }

    fun hashToken(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(token.toByteArray(Charsets.UTF_8)).toHex()
    }

    /** Constant-time comparison so a token check does not leak timing information. */
    fun constantTimeEquals(left: String, right: String): Boolean {
        val a = left.toByteArray(Charsets.UTF_8)
        val b = right.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(a, b)
    }

    fun matchesPin(candidate: String, expected: String): Boolean = constantTimeEquals(candidate, expected)

    /** Creates a token and the digest record the receiver is allowed to keep. */
    fun issueToken(clientId: String, clientName: String, now: Long): IssuedToken {
        val token = generateToken()
        return IssuedToken(
            token = token,
            record = AgentToken(
                hash = hashToken(token),
                clientId = clientId,
                clientName = clientName,
                issuedAt = now,
                expiresAt = now + TOKEN_TTL_MS,
            ),
        )
    }

    private fun ByteArray.toHex(): String = joinToString("") { byte ->
        "%02x".format(byte.toInt() and 0xFF)
    }
}

/** A freshly issued token, with the record that may be persisted by the receiver. */
data class IssuedToken(
    val token: String,
    val record: AgentToken,
)

/**
 * What the receiving device knows about a granted token. The raw secret is never part of it.
 */
@Serializable
data class AgentToken(
    val hash: String,
    val clientId: String,
    val clientName: String,
    val issuedAt: Long,
    val expiresAt: Long,
    val lastUsedAt: Long? = null,
) {
    fun isExpired(now: Long): Boolean = now >= expiresAt
}
