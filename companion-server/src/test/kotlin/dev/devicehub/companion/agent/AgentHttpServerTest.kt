package dev.devicehub.companion.agent

import dev.devicehub.link.LinkContract
import dev.devicehub.link.LinkHealth
import dev.devicehub.link.LinkJson
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test

/**
 * Exercises the real socket server (bind, accept, HTTP framing) on a loopback port.
 */
class AgentHttpServerTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class Storage : AgentStorage {
        private val records = mutableListOf<dev.devicehub.domain.security.AgentToken>()

        override fun storeToken(token: dev.devicehub.domain.security.AgentToken) {
            records.removeAll { it.hash == token.hash }
            records += token
        }

        override fun findToken(hash: String) = records.firstOrNull { it.hash == hash }
        override fun touchToken(hash: String, usedAt: Long) = Unit
        override fun revokeToken(hash: String) = revokeWhere { it.hash == hash }
        override fun revokeClient(clientId: String) = revokeWhere { it.clientId == clientId }
        override fun revokeAll(): Int {
            val count = records.size
            records.clear()
            return count
        }

        override fun tokens(now: Long) = records.filterNot { it.isExpired(now) }
        override fun pruneExpired(now: Long) = revokeWhere { it.isExpired(now) }
        override fun saveReceivedFile(fileName: String, content: ByteArray, senderId: String?): Long = content.size.toLong()
        override fun receivedFileCount() = 0

        private fun revokeWhere(predicate: (dev.devicehub.domain.security.AgentToken) -> Boolean): Int {
            val removed = records.count(predicate)
            records.removeAll(predicate)
            return removed
        }
    }

    private class NoopEvents : AgentEvents {
        override fun onPairingRequested(pin: String, clientName: String, expiresInSeconds: Int) = Unit
        override fun onPairingCompleted(clientName: String) = Unit
        override fun onFileReceived(fileName: String, bytes: Long) = Unit
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `server binds and serves health over real HTTP`() {
        val router = AgentRouter(
            identity = AgentIdentity("device-42", "Test", "android", "Pixel"),
            storage = Storage(),
            events = NoopEvents(),
        )
        val server = AgentHttpServer(router = router, scope = scope, port = 0)
        val port = server.start()
        try {
            assertTrue(port > 0)
            val connection = (URL("http://127.0.0.1:$port${LinkContract.PATH_HEALTH}").openConnection() as HttpURLConnection)
                .apply { connectTimeout = 3000; readTimeout = 3000 }
            assertEquals(200, connection.responseCode)
            val body = BufferedReader(InputStreamReader(connection.inputStream)).readText()
            val health = LinkJson.decodeFromString(LinkHealth.serializer(), body)
            assertEquals("device-42", health.deviceId)
            assertEquals("ok", health.status)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `unknown routes return 404 with a JSON error`() {
        val router = AgentRouter(AgentIdentity("d", "Test", "linux", null), Storage(), NoopEvents())
        val server = AgentHttpServer(router = router, scope = scope, port = 0)
        val port = server.start()
        try {
            val connection = (URL("http://127.0.0.1:$port/nope").openConnection() as HttpURLConnection)
                .apply { connectTimeout = 3000; readTimeout = 3000 }
            assertEquals(404, connection.responseCode)
            val body = BufferedReader(InputStreamReader(connection.errorStream)).readText()
            assertTrue(body.contains("not_found"))
        } finally {
            server.stop()
        }
    }
}
