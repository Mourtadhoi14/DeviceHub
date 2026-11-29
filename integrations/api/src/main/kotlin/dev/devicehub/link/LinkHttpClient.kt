package dev.devicehub.link

import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceHealth
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.PairingChallenge
import dev.devicehub.domain.model.PairingResult
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/**
 * Thin, testable client for the DeviceHub Link v1 protocol.
 * Every network call runs on [Dispatchers.IO]; failures are mapped to [ConnectorError].
 */
class LinkHttpClient(
    private val client: OkHttpClient = defaultClient(),
) {
    suspend fun info(target: LinkTarget): LinkInfo = request(
        target = target,
        path = LinkContract.PATH_INFO,
        method = "GET",
    ).use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw errorFor(response.code, body)
        decode<LinkInfo>(body)
    }

    suspend fun health(target: LinkTarget): DeviceHealth = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        try {
            val request = Request.Builder().url(url(target, LinkContract.PATH_HEALTH)).get().build()
            client.newCall(request).execute().use { response ->
                val elapsed = System.currentTimeMillis() - started
                if (!response.isSuccessful) {
                    DeviceHealth(
                        deviceId = "",
                        reachable = false,
                        latencyMs = null,
                        error = "HTTP ${response.code}",
                    )
                } else {
                    DeviceHealth(deviceId = "", reachable = true, latencyMs = elapsed)
                }
            }
        } catch (io: IOException) {
            DeviceHealth(deviceId = "", reachable = false, latencyMs = null, error = io.readableMessage())
        }
    }

    suspend fun requestPairing(
        target: LinkTarget,
        clientId: String,
        clientName: String,
    ): PairingChallenge {
        val payload = LinkPairRequest(clientId = clientId, clientName = clientName)
        return request(target, LinkContract.PATH_PAIR_REQUEST, "POST", encode(payload)).use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw errorFor(response.code, body)
            val challenge = decode<LinkPairChallenge>(body)
            PairingChallenge(
                pairingId = challenge.pairingId,
                pinLength = challenge.pinLength,
                expiresInSeconds = challenge.expiresInSeconds,
            )
        }
    }

    suspend fun confirmPairing(
        target: LinkTarget,
        pairingId: String,
        pin: String,
        clientId: String,
        clientName: String,
    ): PairingResult {
        val payload = LinkPairConfirm(
            pairingId = pairingId,
            pin = pin,
            clientId = clientId,
            clientName = clientName,
        )
        return request(target, LinkContract.PATH_PAIR_CONFIRM, "POST", encode(payload)).use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw errorFor(response.code, body)
            val result = decode<LinkPairResult>(body)
            PairingResult(
                deviceId = result.deviceId,
                capabilities = result.capabilities.mapNotNull { it.toCapability() }.toSet(),
                token = result.token,
            )
        }
    }

    suspend fun sendKey(target: LinkTarget, token: String, key: RemoteKey) {
        request(
            target = target,
            path = LinkContract.PATH_REMOTE,
            method = "POST",
            body = encode(LinkRemoteKey(key.wireName)),
            token = token,
        ).use { response ->
            if (!response.isSuccessful) throw errorFor(response.code, response.body?.string().orEmpty())
        }
    }

    fun upload(target: LinkTarget, token: String, payload: TransferPayload): Flow<TransferState> = callbackFlow {
        trySend(TransferState.InProgress(0, payload.sizeBytes))
        val request = try {
            Request.Builder()
                .url(
                    url(target, LinkContract.PATH_FILES)
                        .newBuilder()
                        .addQueryParameter("name", payload.displayName)
                        .build(),
                )
                .header(LinkContract.HEADER_AUTH, "${LinkContract.AUTH_SCHEME} $token")
                .put(ProgressRequestBody(payload) { sent -> trySend(TransferState.InProgress(sent, payload.sizeBytes)) })
                .build()
        } catch (invalidName: IllegalArgumentException) {
            trySend(TransferState.Failed("Nom de fichier invalide : ${invalidName.message}"))
            close()
            return@callbackFlow
        }

        val call = client.newCall(request)
        val thread = Thread({
            try {
                call.execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val ack = runCatching { LinkJson.decodeFromString<LinkAck>(body) }.getOrNull()
                        trySend(TransferState.Completed(ack?.bytes ?: payload.sizeBytes))
                    } else {
                        trySend(TransferState.Failed(responseMessage(response.code, body)))
                    }
                }
            } catch (io: IOException) {
                trySend(TransferState.Failed("Transfert interrompu : ${io.readableMessage()}"))
            } finally {
                close()
            }
        }, "devicehub-upload").apply { isDaemon = true; start() }

        awaitClose { call.cancel(); thread.interrupt() }
    }.flowOn(Dispatchers.IO)

    private suspend fun request(
        target: LinkTarget,
        path: String,
        method: String,
        body: String? = null,
        token: String? = null,
    ): Response = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url(target, path))
        if (token != null) builder.header(LinkContract.HEADER_AUTH, "${LinkContract.AUTH_SCHEME} $token")
        val requestBody = body?.toRequestBody(JSON_MEDIA_TYPE)
        builder.method(method, requestBody)
        try {
            client.newCall(builder.build()).execute()
        } catch (io: IOException) {
            throw ConnectorError.Unreachable(io.readableMessage())
        }
    }

    private fun url(target: LinkTarget, path: String): okhttp3.HttpUrl {
        val host = if (target.host.contains(':') && !target.host.startsWith("[")) "[${target.host}]" else target.host
        return okhttp3.HttpUrl.Builder()
            .scheme("http")
            .host(host)
            .port(target.port)
            .encodedPath(path)
            .build()
    }

    private fun encode(payload: Any): String = when (payload) {
        is LinkPairRequest -> LinkJson.encodeToString(LinkPairRequest.serializer(), payload)
        is LinkPairConfirm -> LinkJson.encodeToString(LinkPairConfirm.serializer(), payload)
        is LinkRemoteKey -> LinkJson.encodeToString(LinkRemoteKey.serializer(), payload)
        else -> error("Unsupported payload ${payload::class.java}")
    }

    private inline fun <reified T> decode(body: String): T = try {
        LinkJson.decodeFromString<T>(body)
    } catch (failure: Exception) {
        throw ConnectorError.Protocol("corps illisible (${failure.message})", failure)
    }

    private fun errorFor(code: Int, body: String): ConnectorError = when (code) {
        401, 403 -> ConnectorError.Unauthorized()
        409, 423 -> ConnectorError.Rejected(errorMessage(body))
        404 -> ConnectorError.Protocol("endpoint absent (HTTP 404)")
        in 500..599 -> ConnectorError.Protocol("erreur serveur HTTP $code")
        else -> ConnectorError.Protocol("HTTP $code : ${errorMessage(body)}")
    }

    private fun responseMessage(code: Int, body: String): String = when (code) {
        401, 403 -> "Jeton refusé (HTTP $code)"
        413 -> "Fichier trop volumineux pour l'appareil cible"
        else -> "Échec du transfert (HTTP $code) : ${errorMessage(body)}"
    }

    private fun errorMessage(body: String): String =
        runCatching { LinkJson.decodeFromString<LinkError>(body).message.orEmpty() }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: body.take(200)

    private class ProgressRequestBody(
        private val payload: TransferPayload,
        private val onProgress: (Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = payload.contentType.toMediaType()

        override fun contentLength(): Long = if (payload.sizeBytes >= 0) payload.sizeBytes else -1

        override fun writeTo(sink: BufferedSink) {
            payload.open().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var sent = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    sink.write(buffer, 0, read)
                    sent += read
                    onProgress(sent)
                }
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}

internal fun IOException.readableMessage(): String =
    message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

/** Maps wire-format platform hints used by mDNS/beacons onto capabilities. */
fun linkCapabilitiesFor(vararg capabilities: DeviceCapability): List<String> =
    capabilities.map { it.toWire() }
