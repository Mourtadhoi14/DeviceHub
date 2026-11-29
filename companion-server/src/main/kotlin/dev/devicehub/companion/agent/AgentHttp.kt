package dev.devicehub.companion.agent

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

data class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val contentLength: Long,
    val body: InputStream,
) {
    fun header(name: String): String? = headers[name.lowercase(Locale.ROOT)]

    fun bearerToken(): String? {
        val header = header("authorization") ?: return null
        val prefix = "Bearer "
        return if (header.startsWith(prefix)) header.removePrefix(prefix).trim() else null
    }
}

data class HttpResponse(
    val status: Int,
    val body: ByteArray,
    val contentType: String = "application/json; charset=utf-8",
    val headers: Map<String, String> = emptyMap(),
) {
    companion object {
        fun json(status: Int, body: String): HttpResponse =
            HttpResponse(status = status, body = body.toByteArray())

        fun text(status: Int, body: String): HttpResponse =
            HttpResponse(status = status, body = body.toByteArray(), contentType = "text/plain; charset=utf-8")

        fun empty(status: Int): HttpResponse = HttpResponse(status = status, body = ByteArray(0))
    }
}

/**
 * Minimal, dependency-free HTTP/1.1 request parser for the companion server.
 * It is exposed for tests: request handling never needs a real socket.
 */
object HttpRequestParser {
    private const val MAX_HEADER_BYTES = 16 * 1024
    private const val MAX_BODY_BYTES = 64L * 1024 * 1024

    fun parse(input: InputStream, bodyLimit: Long = MAX_BODY_BYTES): HttpRequest? {
        val requestLine = readLine(input, MAX_HEADER_BYTES) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 3) return null
        val method = parts[0].uppercase(Locale.ROOT)
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = parseQuery(target.substringAfter('?', missingDelimiterValue = ""))

        val headers = mutableMapOf<String, String>()
        var headerBytes = requestLine.length
        while (true) {
            val line = readLine(input, MAX_HEADER_BYTES) ?: return null
            if (line.isEmpty()) break
            headerBytes += line.length
            if (headerBytes > MAX_HEADER_BYTES) return null
            val separator = line.indexOf(':')
            if (separator <= 0) continue
            headers[line.substring(0, separator).trim().lowercase(Locale.ROOT)] =
                line.substring(separator + 1).trim()
        }

        val contentLength = headers["content-length"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        if (contentLength > bodyLimit) {
            return HttpRequest(method, path, query, headers, contentLength, InputStream.nullInputStream())
        }
        val body = LimitedInputStream(input, contentLength)
        return HttpRequest(method, path, query, headers, contentLength, body)
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split('&').mapNotNull { pair ->
            if (pair.isBlank()) return@mapNotNull null
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', missingDelimiterValue = "")
            urlDecode(key) to urlDecode(value)
        }.toMap()
    }

    private fun urlDecode(value: String): String =
        java.net.URLDecoder.decode(value, Charsets.UTF_8.name())

    private fun readLine(input: InputStream, limit: Int): String? {
        val buffer = ByteArrayOutputStream()
        var previous = -1
        while (true) {
            val current = input.read()
            if (current == -1) return if (buffer.size() == 0) null else buffer.toString(Charsets.UTF_8.name())
            if (current == '\n'.code) {
                val bytes = buffer.toByteArray()
                val length = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, length, Charsets.UTF_8)
            }
            buffer.write(current)
            if (buffer.size() > limit) return null
            previous = current
        }
    }

    /** Reads at most [limit] bytes from the underlying stream, always reporting the declared length. */
    private class LimitedInputStream(
        private val delegate: InputStream,
        private val limit: Long,
    ) : InputStream() {
        private var read = 0L

        override fun read(): Int {
            if (read >= limit) return -1
            val value = delegate.read()
            if (value >= 0) read++
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (read >= limit) return -1
            val allowed = minOf(len.toLong(), limit - read).toInt()
            val count = delegate.read(b, off, allowed)
            if (count > 0) read += count
            return count
        }
    }
}

internal fun statusText(status: Int): String = when (status) {
    200 -> "OK"
    201 -> "Created"
    400 -> "Bad Request"
    401 -> "Unauthorized"
    404 -> "Not Found"
    405 -> "Method Not Allowed"
    409 -> "Conflict"
    413 -> "Payload Too Large"
    500 -> "Internal Server Error"
    501 -> "Not Implemented"
    else -> "Unknown"
}
