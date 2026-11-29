package dev.devicehub.link

import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import java.io.ByteArrayInputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Before
import org.junit.Test

class LinkHttpClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: LinkHttpClient
    private lateinit var target: LinkTarget

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = LinkHttpClient()
        target = LinkTarget(server.hostName, server.port)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `info maps the wire payload to the protocol model`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """{"id":"agent-1","name":"Bureau","platform":"linux","capabilities":["files","health"],"model":"ThinkPad"}""",
                ),
        )
        val info = client.info(target)
        assertEquals("agent-1", info.id)
        assertEquals("Bureau", info.name)
        assertEquals(setOf(dev.devicehub.domain.model.DeviceCapability.FILE_TRANSFER, dev.devicehub.domain.model.DeviceCapability.HEALTH_CHECK), info.capabilitySet)

        val request = server.takeRequest()
        assertEquals("/dh/v1/info", request.path)
    }

    @Test
    fun `pairing round trip returns a token`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"pairingId":"p-1","pinLength":6,"expiresInSeconds":120}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"deviceId":"agent-1","token":"secret-token","capabilities":["remote","files"]}""",
            ),
        )

        val challenge = client.requestPairing(target, "client-1", "Pixel")
        assertEquals("p-1", challenge.pairingId)
        assertEquals(6, challenge.pinLength)

        val result = client.confirmPairing(target, "p-1", "123456", "client-1", "Pixel")
        assertEquals("agent-1", result.deviceId)
        assertEquals("secret-token", result.token)
        assertTrue(result.capabilities.contains(dev.devicehub.domain.model.DeviceCapability.REMOTE_CONTROL))
    }

    @Test
    fun `unauthorized responses map to ConnectorError Unauthorized`() {
        runBlocking {
            server.enqueue(
                MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized","message":"jeton refusé"}"""),
            )
            assertFailsWith<ConnectorError.Unauthorized> {
                client.sendKey(target, "bad-token", RemoteKey.UP)
            }
        }
    }

    @Test
    fun `unreachable agent maps to ConnectorError Unreachable`() {
        runBlocking {
            server.shutdown()
            assertFailsWith<ConnectorError.Unreachable> {
                client.info(target)
            }
        }
    }

    @Test
    fun `upload streams the payload and reports progress then completion`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody("""{"ok":true,"fileName":"note.txt","bytes":11}"""),
        )
        val payloadBytes = "hello world".toByteArray()
        val payload = TransferPayload(
            displayName = "note.txt",
            sizeBytes = payloadBytes.size.toLong(),
            contentType = "text/plain",
        ) { ByteArrayInputStream(payloadBytes) }

        val states = client.upload(target, "token", payload).toList()
        assertTrue(states.first() is TransferState.InProgress)
        val completed = states.last()
        assertTrue(completed is TransferState.Completed)
        assertEquals(11L, (completed as TransferState.Completed).bytesSent)

        val recorded = server.takeRequest()
        assertEquals("/dh/v1/files?name=note.txt", recorded.path)
        assertEquals("hello world", recorded.body.readUtf8())
        assertEquals("Bearer token", recorded.getHeader("Authorization"))
    }

    @Test
    fun `server error during upload fails the flow instead of pretending success`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(413).setBody("""{"error":"too_large"}"""))
        val payload = TransferPayload("big.bin", 3, "application/octet-stream") {
            ByteArrayInputStream(byteArrayOf(1, 2, 3))
        }
        val states = client.upload(target, "token", payload).toList()
        assertTrue(states.last() is TransferState.Failed)
    }

    @Test
    fun `truncated response fails with a protocol error`() {
        runBlocking {
            server.enqueue(
                MockResponse().setResponseCode(200).setBody("not-json").setSocketPolicy(SocketPolicy.DISCONNECT_AT_END),
            )
            assertFailsWith<ConnectorError.Protocol> { client.info(target) }
        }
    }

    @Test
    fun `capability wire names round trip`() {
        assertEquals(
            "remote",
            dev.devicehub.domain.model.DeviceCapability.REMOTE_CONTROL.toWire(),
        )
        assertEquals(
            dev.devicehub.domain.model.DeviceCapability.FILE_TRANSFER,
            "files".toCapability(),
        )
    }
}
