package dev.devicehub.domain.security

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pairing secrets used by the DeviceHub Link protocol.
 *
 * - The PIN is short, displayed on the receiving device and typed by the person pairing.
 * - The token is a 256-bit random bearer secret handed out once to the pairer.
 * - Only a SHA-256 digest of the token is stored by the receiving device.
 */
object PairingTokens {
    private val random = SecureRandom()

    const val PIN_LENGTH = 6
    const val TOKEN_BYTES = 32
    const val TOKEN_TTL_REFRESH_HINT_SECONDS = 3600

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

    private fun ByteArray.toHex(): String = joinToString("") { byte ->
        "%02x".format(byte.toInt() and 0xFF)
    }
}
