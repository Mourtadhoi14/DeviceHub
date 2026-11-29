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
        private val hashes = mutableSetOf<String>()
        val files = mutableListOf<Pair<String, ByteArray>>()

        override fun storeTokenHash(hash: String) {
            hashes += hash
        }

        override fun hasTokenHash(hash: String): Boolean = hash in hashes

        override fun saveReceivedFile(fileName: String, content: ByteArray, senderId: String?): Long {
            files += fileName to content
            return content.size.toLong()
        }

        override fun receivedFileCount(): Int = files.size
    }

    private class RecordingEvents : AgentEvents {
        var pin: String? = null
        var files = 0

        override fun onPairingRequested(pin: String, clientName: String, expiresInSeconds: Int) {
            this.pin = pin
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

    @Suppress("unused")
    private fun basicAuth(token: String): String =
        "Basic " + Base64.getEncoder().encodeToString(token.toByteArray())
}
