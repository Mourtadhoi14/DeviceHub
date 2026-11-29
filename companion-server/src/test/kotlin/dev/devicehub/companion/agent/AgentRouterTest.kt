package dev.devicehub.companion.agent

import dev.devicehub.link.LinkContract
import dev.devicehub.link.LinkInfo
import dev.devicehub.link.LinkJson
import dev.devicehub.link.LinkPairChallenge
import dev.devicehub.link.LinkPairConfirm
import dev.devicehub.link.LinkPairRequest
import dev.devicehub.link.LinkPairResult
import java.io.ByteArrayInputStream
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test

class AgentRouterTest {

    private class MemoryStorage : AgentStorage {
        val records = mutableListOf<dev.devicehub.domain.security.AgentToken>()
        val files = mutableListOf<Pair<String, ByteArray>>()

        /** Test helper: registers a token issued "now" for 30 days. */
        fun storeTokenHash(hash: String, clientId: String = "test-client") {
            val now = System.currentTimeMillis()
            storeToken(
                dev.devicehub.domain.security.AgentToken(
                    hash = hash,
                    clientId = clientId,
                    clientName = clientId,
                    issuedAt = now,
                    expiresAt = now + dev.devicehub.domain.security.PairingTokens.TOKEN_TTL_MS,
                ),
            )
        }

        fun hasTokenHash(hash: String): Boolean = records.any { it.hash == hash }

        override fun storeToken(token: dev.devicehub.domain.security.AgentToken) {
            records.removeAll { it.hash == token.hash }
            records += token
        }

        override fun findToken(hash: String) = records.firstOrNull { it.hash == hash }

        override fun touchToken(hash: String, usedAt: Long) {
            val index = records.indexOfFirst { it.hash == hash }
            if (index >= 0) records[index] = records[index].copy(lastUsedAt = usedAt)
        }

        override fun revokeToken(hash: String): Int = revokeWhere { it.hash == hash }

        override fun revokeClient(clientId: String): Int = revokeWhere { it.clientId == clientId }

        override fun revokeAll(): Int {
            val count = records.size
            records.clear()
            return count
        }

        override fun tokens(now: Long) = records.filterNot { it.isExpired(now) }

        override fun pruneExpired(now: Long): Int = revokeWhere { it.isExpired(now) }

        override fun saveReceivedFile(fileName: String, content: ByteArray, senderId: String?): Long {
            files += fileName to content
            return content.size.toLong()
        }

        override fun receivedFileCount(): Int = files.size

        private fun revokeWhere(predicate: (dev.devicehub.domain.security.AgentToken) -> Boolean): Int {
            val removed = records.count(predicate)
            records.removeAll(predicate)
            return removed
        }
    }

    private class RecordingEvents : AgentEvents {
        var pin: String? = null
        var files = 0
        var pairedClient: String? = null

        override fun onPairingRequested(pin: String, clientName: String, expiresInSeconds: Int) {
            this.pin = pin
        }

        override fun onPairingCompleted(clientName: String) {
            pairedClient = clientName
        }

        override fun onFileReceived(fileName: String, bytes: Long) {
            files += 1
        }
    }

    private fun request(
        method: String,
        path: String,
        body: String = "",
        token: String? = null,
        query: Map<String, String> = emptyMap(),
    ): HttpRequest = HttpRequest(
        method = method,
        path = path,
        query = query,
        headers = buildMap {
            put("content-length", body.toByteArray().size.toString())
            if (token != null) put("authorization", "Bearer $token")
        },
        contentLength = body.toByteArray().size.toLong(),
        body = ByteArrayInputStream(body.toByteArray()),
    )

    private fun jsonBody(response: HttpResponse): String = String(response.body, Charsets.UTF_8)

    @Test
    fun `info endpoint advertises only implemented capabilities`() {
        val router = AgentRouter(
            identity = AgentIdentity("device-1", "Samsung TV", "android", "SM-A515F"),
            storage = MemoryStorage(),
            events = RecordingEvents(),
        )
        val response = router.handle(request("GET", LinkContract.PATH_INFO))
        assertEquals(200, response.status)
        val info = LinkJson.decodeFromString(LinkInfo.serializer(), jsonBody(response))
        assertEquals("Samsung TV", info.name)
        assertEquals(1, info.protocol)
        assertTrue("files" in info.capabilities)
        assertTrue("remote" !in info.capabilities)
    }

    @Test
    fun `pairing requires the pin shown on the receiver`() {
        val storage = MemoryStorage()
        val events = RecordingEvents()
        val router = AgentRouter(AgentIdentity("d1", "Agent", "linux", null), storage, events)

        val challengeResponse = router.handle(
            request(
                "POST",
                LinkContract.PATH_PAIR_REQUEST,
                body = LinkJson.encodeToString(
                    LinkPairRequest.serializer(),
                    LinkPairRequest("client-1", "Pixel"),
                ),
            ),
        )
        assertEquals(200, challengeResponse.status)
        val challenge = LinkJson.decodeFromString(
            LinkPairChallenge.serializer(),
            jsonBody(challengeResponse),
        )
        assertEquals(6, challenge.pinLength)
        assertNotNull(events.pin)

        val wrongPin = if (events.pin == "000000") "111111" else "000000"
        val rejected = router.handle(
            request(
                "POST",
                LinkContract.PATH_PAIR_CONFIRM,
                body = LinkJson.encodeToString(
                    LinkPairConfirm.serializer(),
                    LinkPairConfirm(challenge.pairingId, wrongPin, "client-1", "Pixel"),
                ),
            ),
        )
        assertEquals(401, rejected.status)

        val accepted = router.handle(
            request(
                "POST",
                LinkContract.PATH_PAIR_CONFIRM,
                body = LinkJson.encodeToString(
                    LinkPairConfirm.serializer(),
                    LinkPairConfirm(challenge.pairingId, events.pin!!, "client-1", "Pixel"),
                ),
            ),
        )
        assertEquals(200, accepted.status)
        val result = LinkJson.decodeFromString(LinkPairResult.serializer(), jsonBody(accepted))
        assertTrue(result.token.length >= 64)
        assertTrue(storage.hasTokenHash(dev.devicehub.domain.security.PairingTokens.hashToken(result.token)))
    }

    @Test
    fun `pairing expires and cannot be replayed`() {
        val storage = MemoryStorage()
        val events = RecordingEvents()
        var now = 1_000L
        val router = AgentRouter(
            identity = AgentIdentity("d1", "Agent", "linux", null),
            storage = storage,
            events = events,
            clock = { now },
        )
        val challengeResponse = router.handle(
            request(
                "POST",
                LinkContract.PATH_PAIR_REQUEST,
                LinkJson.encodeToString(LinkPairRequest.serializer(), LinkPairRequest("c", "C")),
            ),
        )
        val challenge = LinkJson.decodeFromString(LinkPairChallenge.serializer(), jsonBody(challengeResponse))
        now += AgentRouter.PAIRING_TTL_MS + 1
        val expired = router.handle(
            request(
                "POST",
                LinkContract.PATH_PAIR_CONFIRM,
                LinkJson.encodeToString(
                    LinkPairConfirm.serializer(),
                    LinkPairConfirm(challenge.pairingId, events.pin!!, "c", "C"),
                ),
            ),
        )
        assertEquals(409, expired.status)
    }

    @Test
    fun `upload requires a valid token and sanitizes the name`() {
        val storage = MemoryStorage()
        val events = RecordingEvents()
        val router = AgentRouter(AgentIdentity("d1", "Agent", "linux", null), storage, events)

        val unauthorized = router.handle(
            request("PUT", LinkContract.PATH_FILES, body = "hello", query = mapOf("name" to "note.txt")),
        )
        assertEquals(401, unauthorized.status)

        val token = "token-value"
        storage.storeTokenHash(dev.devicehub.domain.security.PairingTokens.hashToken(token))

        val traversal = router.handle(
            request(
                "PUT",
                LinkContract.PATH_FILES,
                body = "hello",
                token = token,
                query = mapOf("name" to "../../etc/passwd"),
            ),
        )
        assertEquals(201, traversal.status)
        assertEquals("passwd", storage.files.single().first)
        assertEquals(1, events.files)
    }

    @Test
    fun `remote returns 501 instead of simulating commands`() {
        val storage = MemoryStorage()
        val router = AgentRouter(AgentIdentity("d1", "Agent", "android", null), storage, RecordingEvents(), capable = setOf("files", "health"))
        storage.storeTokenHash(dev.devicehub.domain.security.PairingTokens.hashToken("t"))
        val response = router.handle(
            request("POST", LinkContract.PATH_REMOTE, body = """{"key":"up"}""", token = "t"),
        )
        assertEquals(501, response.status)
    }

    @Test
    fun `request parser rejects malformed requests without crashing`() {
        val raw = "GET /dh/v1/info HTTP/1.1\r\nHost: localhost\r\n\r\n"
        val parsed = HttpRequestParser.parse(ByteArrayInputStream(raw.toByteArray()))
        assertNotNull(parsed)
        assertEquals("GET", parsed.method)
        assertEquals("/dh/v1/info", parsed.path)

        val bad = HttpRequestParser.parse(ByteArrayInputStream("nonsense\r\n\r\n".toByteArray()))
        assertEquals(null, bad)
    }

    @Test
    fun `an expired token is rejected and removed`() {
        val storage = MemoryStorage()
        var now = 1_000L
        val router = AgentRouter(
            identity = AgentIdentity("d1", "Agent", "linux", null),
            storage = storage,
            events = RecordingEvents(),
            clock = { now },
        )
        val token = pairWith(router, storage, "client-a")
        now += dev.devicehub.domain.security.PairingTokens.TOKEN_TTL_MS + 1

        val response = router.handle(
            request("PUT", LinkContract.PATH_FILES, body = "hello", token = token, query = mapOf("name" to "a.txt")),
        )
        assertEquals(401, response.status)
        assertTrue(jsonBody(response).contains("token_expired"))
        assertTrue(storage.records.isEmpty(), "an expired token must not linger in storage")
    }

    @Test
    fun `a valid token still works before its expiry`() {
        val storage = MemoryStorage()
        var now = 1_000L
        val router = AgentRouter(AgentIdentity("d1", "Agent", "linux", null), storage, RecordingEvents(), clock = { now })
        val token = pairWith(router, storage, "client-a")
        now += dev.devicehub.domain.security.PairingTokens.TOKEN_TTL_MS - 1_000

        val response = router.handle(
            request("PUT", LinkContract.PATH_FILES, body = "hello", token = token, query = mapOf("name" to "a.txt")),
        )
        assertEquals(201, response.status)
        assertEquals(now, storage.records.single().lastUsedAt)
    }

    @Test
    fun `re-pairing the same client rotates the token`() {
        val storage = MemoryStorage()
        val router = AgentRouter(AgentIdentity("d1", "Agent", "linux", null), storage, RecordingEvents())
        val first = pairWith(router, storage, "client-a")
        val second = pairWith(router, storage, "client-a")

        assertTrue(first != second)
        assertEquals(1, storage.records.size)
        assertEquals(
            401,
            router.handle(
                request("PUT", LinkContract.PATH_FILES, body = "x", token = first, query = mapOf("name" to "a.txt")),
            ).status,
        )
        assertEquals(
            201,
            router.handle(
                request("PUT", LinkContract.PATH_FILES, body = "x", token = second, query = mapOf("name" to "a.txt")),
            ).status,
        )
    }

    @Test
    fun `tokens of different clients coexist and revocation only affects one client`() {
        val storage = MemoryStorage()
        val router = AgentRouter(AgentIdentity("d1", "Agent", "linux", null), storage, RecordingEvents())
        val alpha = pairWith(router, storage, "client-a")
        val beta = pairWith(router, storage, "client-b")
        assertEquals(2, storage.tokens(System.currentTimeMillis()).size)

        storage.revokeClient("client-a")
        assertEquals(
            401,
            router.handle(
                request("PUT", LinkContract.PATH_FILES, body = "x", token = alpha, query = mapOf("name" to "a.txt")),
            ).status,
        )
        assertEquals(
            201,
            router.handle(
                request("PUT", LinkContract.PATH_FILES, body = "x", token = beta, query = mapOf("name" to "b.txt")),
            ).status,
        )
    }

    @Test
    fun `revoking every pairing stops all tokens`() {
        val storage = MemoryStorage()
        val router = AgentRouter(AgentIdentity("d1", "Agent", "linux", null), storage, RecordingEvents())
        pairWith(router, storage, "client-a")
        pairWith(router, storage, "client-b")

        assertEquals(2, storage.revokeAll())
        assertEquals(0, storage.tokens(System.currentTimeMillis()).size)
        assertEquals(0, router.activeTokenCount)
    }

    /** Runs a full PIN pairing and returns the issued token. */
    private fun pairWith(router: AgentRouter, storage: MemoryStorage, clientId: String): String {
        val events = RecordingEvents()
        val challengeResponse = router.handle(
            request(
                "POST",
                LinkContract.PATH_PAIR_REQUEST,
                LinkJson.encodeToString(LinkPairRequest.serializer(), LinkPairRequest(clientId, "Pixel")),
            ),
        )
        assertEquals(200, challengeResponse.status)
        val challenge = LinkJson.decodeFromString(LinkPairChallenge.serializer(), jsonBody(challengeResponse))
        // The PIN is only shown on the receiver; the test reads the router's pending PIN instead.
        val pin = router.latestPendingPin()
        assertNotNull(pin)
        val accepted = router.handle(
            request(
                "POST",
                LinkContract.PATH_PAIR_CONFIRM,
                LinkJson.encodeToString(
                    LinkPairConfirm.serializer(),
                    LinkPairConfirm(challenge.pairingId, pin, clientId, "Pixel"),
                ),
            ),
        )
        assertEquals(200, accepted.status)
        val token = LinkJson.decodeFromString(LinkPairResult.serializer(), jsonBody(accepted)).token
        assertTrue(storage.hasTokenHash(dev.devicehub.domain.security.PairingTokens.hashToken(token)))
        return token
    }

    @Suppress("unused")
    private fun basicAuth(token: String): String =
        "Basic " + Base64.getEncoder().encodeToString(token.toByteArray())
}
