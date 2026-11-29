package dev.devicehub.domain.security

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PairingTokensTest {

    @Test
    fun `pin has the requested length and only digits`() {
        repeat(50) {
            val pin = PairingTokens.generatePin()
            assertEquals(PairingTokens.PIN_LENGTH, pin.length)
            assertTrue(pin.all { it.isDigit() })
        }
    }

    @Test
    fun `tokens are 256-bit hex strings and unique`() {
        val tokens = (1..100).map { PairingTokens.generateToken() }
        assertEquals(tokens.size, tokens.toSet().size)
        assertTrue(tokens.all { it.length == 64 && it.all { char -> char in "0123456789abcdef" } })
    }

    @Test
    fun `hash is stable and token comparison is exact`() {
        val token = PairingTokens.generateToken()
        assertEquals(PairingTokens.hashToken(token), PairingTokens.hashToken(token))
        assertFalse(PairingTokens.constantTimeEquals(token, token.dropLast(1)))
        assertTrue(PairingTokens.matchesPin("123456", "123456"))
        assertFalse(PairingTokens.matchesPin("123457", "123456"))
    }

    @Test
    fun `hash never equals the raw token`() {
        val token = PairingTokens.generateToken()
        assertFalse(PairingTokens.hashToken(token).contains(token))
    }
}
