package dev.devicehub.smoke

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.devicehub.companion.server.AndroidAgentStorage
import dev.devicehub.domain.security.PairingTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke test for the receiving side stored on the device: token digests plus metadata survive a
 * new storage instance (real SharedPreferences), expire on schedule, rotate per client and can be
 * revoked. Uses only digests, like production.
 */
@RunWith(AndroidJUnit4::class)
class AgentTokenStorageSmokeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clearTokens() {
        AndroidAgentStorage(context).revokeAll()
    }

    @Test
    fun tokensArePersistedWithExpiry() {
        val now = System.currentTimeMillis()
        val issued = PairingTokens.issueToken("smoke-client", "Pixel de test", now)
        AndroidAgentStorage(context).storeToken(issued.record)

        // A fresh instance reads the persisted digest, its client and its expiry.
        val reloaded = AndroidAgentStorage(context).findToken(issued.record.hash)
        assertEquals("smoke-client", reloaded?.clientId)
        assertEquals(now + PairingTokens.TOKEN_TTL_MS, reloaded?.expiresAt)
        assertEquals(1, AndroidAgentStorage(context).tokens(now).size)
        assertTrue(AndroidAgentStorage(context).tokens(now + PairingTokens.TOKEN_TTL_MS).isEmpty())
    }

    @Test
    fun expiredTokensArePruned() {
        val now = System.currentTimeMillis()
        val issued = PairingTokens.issueToken("smoke-client", "Pixel de test", now)
        val storage = AndroidAgentStorage(context)
        storage.storeToken(issued.record)

        assertEquals(1, storage.pruneExpired(now + PairingTokens.TOKEN_TTL_MS + 1))
        assertNull(storage.findToken(issued.record.hash))
    }

    @Test
    fun rePairingRotatesAndRevokeAllClearsEverything() {
        val now = System.currentTimeMillis()
        val first = PairingTokens.issueToken("smoke-client", "Pixel", now)
        val storage = AndroidAgentStorage(context)
        storage.storeToken(first.record)

        // Rotation: the previous token of the same client is revoked before the new one is stored.
        storage.revokeClient("smoke-client")
        assertNull(storage.findToken(first.record.hash))

        val second = PairingTokens.issueToken("smoke-client", "Pixel", now + 1)
        storage.storeToken(second.record)
        assertEquals(1, storage.activeCount())

        assertEquals(1, storage.revokeAll())
        assertEquals(0, storage.activeCount())
    }

    private fun AndroidAgentStorage.activeCount(): Int = tokens(System.currentTimeMillis()).size
}
