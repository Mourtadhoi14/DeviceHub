package dev.devicehub.companion.agent

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A small blocking HTTP/1.1 server bound to a local port. Each connection is handled in its own
 * coroutine on the IO dispatcher; connections are closed after a single request.
 */
class AgentHttpServer(
    private val router: AgentRouter,
    private val scope: CoroutineScope,
    private val port: Int = 8787,
    private val onError: (String) -> Unit = {},
) {
    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)

    val boundPort: Int get() = serverSocket?.localPort ?: port

    fun start(): Int {
        if (running.get()) return boundPort
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(port))
        serverSocket = socket
        running.set(true)
        scope.launch(Dispatchers.IO) {
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (closed: SocketException) {
                    break
                } catch (failure: Exception) {
                    onError("Accept impossible : ${failure.message}")
                    break
                }
                launch(Dispatchers.IO) { handleConnection(client) }
            }
        }
        return boundPort
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun handleConnection(socket: Socket) {
        socket.use { client ->
            client.soTimeout = SOCKET_TIMEOUT_MS
            try {
                val input = BufferedInputStream(client.getInputStream())
                val request = HttpRequestParser.parse(input) ?: run {
                    writeResponse(client, HttpResponse.text(400, "Requête invalide"))
                    return
                }
                val response = withContext(Dispatchers.IO) { router.handle(request) }
                writeResponse(client, response)
            } catch (failure: Exception) {
                onError("Connexion interrompue : ${failure.message}")
                runCatching { writeResponse(client, HttpResponse.text(500, "Erreur interne")) }
            }
        }
    }

    private fun writeResponse(client: Socket, response: HttpResponse) {
        val output = BufferedOutputStream(client.getOutputStream())
        val header = buildString {
            append("HTTP/1.1 ${response.status} ${statusText(response.status)}\r\n")
            append("Content-Type: ${response.contentType}\r\n")
            append("Content-Length: ${response.body.size}\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n")
            response.headers.forEach { (key, value) -> append("$key: $value\r\n") }
            append("\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(response.body)
        output.flush()
    }

    private companion object {
        const val SOCKET_TIMEOUT_MS = 15_000
    }
}
