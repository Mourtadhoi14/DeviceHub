package dev.devicehub.companion.agent

import dev.devicehub.domain.security.AgentToken
import dev.devicehub.domain.security.PairingTokens
import dev.devicehub.link.LinkAck
import dev.devicehub.link.LinkContract
import dev.devicehub.link.LinkError
import dev.devicehub.link.LinkHealth
import dev.devicehub.link.LinkInfo
import dev.devicehub.link.LinkJson
import dev.devicehub.link.LinkPairChallenge
import dev.devicehub.link.LinkPairConfirm
import dev.devicehub.link.LinkPairRequest
import dev.devicehub.link.LinkPairResult
import dev.devicehub.link.toWire
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class AgentIdentity(
    val id: String,
    val name: String,
    val platform: String,
    val model: String?,
    val firmware: String? = null,
)

/**
 * Storage the server needs. Implemented by Android storage and by in-memory test doubles.
 *
 * Only token digests are stored, together with the client that obtained them and their expiry.
 * Implementations must treat a stored token as invalid once `expiresAt` is reached.
 */
interface AgentStorage {
    fun storeToken(token: AgentToken)

    /** Returns the stored record for a digest, expired or not; callers enforce expiry. */
    fun findToken(hash: String): AgentToken?

    fun touchToken(hash: String, usedAt: Long)

    fun revokeToken(hash: String): Int

    /** Revokes every token issued to [clientId]. Used for rotation on re-pairing. */
    fun revokeClient(clientId: String): Int

    /** Revokes every token: the local "unpair everything" action. Returns how many were active. */
    fun revokeAll(): Int

    /** Non-expired tokens. */
    fun tokens(now: Long): List<AgentToken>

    /** Drops expired records; returns how many were removed. */
    fun pruneExpired(now: Long): Int

    fun saveReceivedFile(fileName: String, content: ByteArray, senderId: String?): Long
    fun receivedFileCount(): Int
}

interface AgentEvents {
    fun onPairingRequested(pin: String, clientName: String, expiresInSeconds: Int)
    fun onPairingCompleted(clientName: String)
    fun onFileReceived(fileName: String, bytes: Long)
}

data class PendingPairing(
    val pairingId: String,
    val pin: String,
    val clientId: String,
    val clientName: String,
    val expiresAt: Long,
    var attempts: Int = 0,
)

/**
 * DeviceHub Link v1 request router. Pure Kotlin: no Android dependencies, fully unit-testable.
 *
 * Security properties enforced here:
 *  - Pairing requires a PIN generated on this device and shown to the local user.
 *  - Only a SHA-256 digest of the issued token is stored.
 *  - Tokens expire ([PairingTokens.TOKEN_TTL_MS]) and are rotated when the same client re-pairs.
 *  - Revoked and expired tokens are rejected with 401, never silently accepted.
 *  - File names are sanitized; uploads are capped; the sender must present a valid token.
 *  - Unsupported capabilities return 501 instead of pretending to work.
 *
 * Expiry, rotation and revocation are local policies: no wire field was added, so the protocol
 * stays v1 and older clients keep working.
 */
class AgentRouter(
    private val identity: AgentIdentity,
    private val storage: AgentStorage,
    private val events: AgentEvents,
    private val clock: () -> Long = System::currentTimeMillis,
    private val capable: Set<String> = setOf("files", "health"),
) {
    private val pending = ConcurrentHashMap<String, PendingPairing>()
    private val startedAt = clock()
    private val requestCounter = AtomicInteger(0)

    init {
        storage.pruneExpired(clock())
    }

    val requestsServed: Int get() = requestCounter.get()
    val pendingCount: Int get() = pending.size
    val activeTokenCount: Int get() = storage.tokens(clock()).size

    fun handle(request: HttpRequest): HttpResponse {
        requestCounter.incrementAndGet()
        return when {
            request.path == LinkContract.PATH_INFO && request.method == "GET" -> info()
            request.path == LinkContract.PATH_HEALTH && request.method == "GET" -> health()
            request.path == LinkContract.PATH_PAIR_REQUEST && request.method == "POST" -> pairRequest(request)
            request.path == LinkContract.PATH_PAIR_CONFIRM && request.method == "POST" -> pairConfirm(request)
            request.path == LinkContract.PATH_REMOTE && request.method == "POST" -> remote(request)
            request.path == LinkContract.PATH_FILES && request.method == "PUT" -> upload(request)
            else -> error(404, "not_found", "Endpoint inconnu : ${request.method} ${request.path}")
        }
    }

    fun latestPendingPin(): String? =
        pending.values.filter { it.expiresAt > clock() }.maxByOrNull { it.expiresAt }?.pin

    private fun info(): HttpResponse {
        val payload = LinkInfo(
            id = identity.id,
            name = identity.name,
            platform = identity.platform,
            protocol = LinkContract.PROTOCOL_VERSION,
            capabilities = capable.sorted(),
            model = identity.model,
            firmware = identity.firmware,
        )
        return HttpResponse.json(200, LinkJson.encodeToString(LinkInfo.serializer(), payload))
    }

    private fun health(): HttpResponse {
        val payload = LinkHealth(
            deviceId = identity.id,
            uptimeSeconds = ((clock() - startedAt) / 1000).coerceAtLeast(0),
            filesReceived = storage.receivedFileCount(),
        )
        return HttpResponse.json(200, LinkJson.encodeToString(LinkHealth.serializer(), payload))
    }

    private fun pairRequest(request: HttpRequest): HttpResponse {
        val payload = request.readJson<LinkPairRequest>()
            ?: return error(400, "bad_request", "Corps JSON invalide.")
        if (payload.clientId.isBlank() || payload.clientName.isBlank()) {
            return error(400, "bad_request", "clientId et clientName sont obligatoires.")
        }
        val pairingId = PairingTokens.generatePairingId()
        val pin = PairingTokens.generatePin()
        val pendingPairing = PendingPairing(
            pairingId = pairingId,
            pin = pin,
            clientId = payload.clientId,
            clientName = payload.clientName.take(80),
            expiresAt = clock() + PAIRING_TTL_MS,
        )
        pending[pairingId] = pendingPairing
        events.onPairingRequested(pin, pendingPairing.clientName, (PAIRING_TTL_MS / 1000).toInt())
        val challenge = LinkPairChallenge(
            pairingId = pairingId,
            pinLength = PairingTokens.PIN_LENGTH,
            expiresInSeconds = (PAIRING_TTL_MS / 1000).toInt(),
        )
        return HttpResponse.json(200, LinkJson.encodeToString(LinkPairChallenge.serializer(), challenge))
    }

    private fun pairConfirm(request: HttpRequest): HttpResponse {
        val payload = request.readJson<LinkPairConfirm>()
            ?: return error(400, "bad_request", "Corps JSON invalide.")
        val pendingPairing = pending[payload.pairingId]
            ?: return error(409, "pairing_expired", "Aucune demande d'appairage en attente.")
        if (pendingPairing.expiresAt < clock()) {
            pending.remove(payload.pairingId)
            return error(409, "pairing_expired", "Code expiré : relancez l'appairage.")
        }
        if (pendingPairing.attempts >= MAX_PIN_ATTEMPTS) {
            pending.remove(payload.pairingId)
            return error(409, "too_many_attempts", "Trop de tentatives : demande invalidée.")
        }
        if (!PairingTokens.matchesPin(payload.pin, pendingPairing.pin) ||
            pendingPairing.clientId != payload.clientId
        ) {
            pendingPairing.attempts += 1
            return error(401, "bad_pin", "Code PIN incorrect.")
        }

        pending.remove(payload.pairingId)
        val now = clock()
        storage.pruneExpired(now)
        // Rotation: a new pairing replaces every token previously issued to this client.
        storage.revokeClient(payload.clientId)
        val issued = PairingTokens.issueToken(
            clientId = payload.clientId,
            clientName = payload.clientName.ifBlank { pendingPairing.clientName }.take(80),
            now = now,
        )
        storage.storeToken(issued.record)
        events.onPairingCompleted(issued.record.clientName)
        val result = LinkPairResult(
            deviceId = identity.id,
            token = issued.token,
            capabilities = capable.sorted(),
        )
        return HttpResponse.json(200, LinkJson.encodeToString(LinkPairResult.serializer(), result))
    }

    private fun remote(request: HttpRequest): HttpResponse {
        authorize(request)?.let { return it }
        return error(
            501,
            "remote_unavailable",
            "Ce compagnon n'implémente pas l'injection d'entrées système. Aucune commande simulée.",
        )
    }

    private fun upload(request: HttpRequest): HttpResponse {
        authorize(request)?.let { return it }
        if ("files" !in capable) {
            return error(501, "files_unavailable", "Ce compagnon n'accepte pas de fichiers.")
        }
        if (request.contentLength > LinkContract.MAX_UPLOAD_BYTES) {
            return error(413, "too_large", "Fichier trop volumineux.")
        }
        val rawName = request.query["name"].orEmpty()
        val safeName = sanitizeFileName(rawName)
            ?: return error(400, "bad_name", "Nom de fichier invalide.")
        val content = request.body.readBytes()
        if (content.size.toLong() != request.contentLength) {
            return error(400, "truncated", "Corps de requête incomplet.")
        }
        val bytes = storage.saveReceivedFile(safeName, content, senderId = null)
        events.onFileReceived(safeName, bytes)
        val ack = LinkAck(ok = true, fileName = safeName, bytes = bytes)
        return HttpResponse.json(201, LinkJson.encodeToString(LinkAck.serializer(), ack))
    }

    /** Returns an error response when the request is not allowed, `null` when it is. */
    private fun authorize(request: HttpRequest): HttpResponse? {
        val token = request.bearerToken()
            ?: return error(401, "unauthorized", "Jeton d'appairage requis.")
        val now = clock()
        val record = storage.findToken(PairingTokens.hashToken(token))
            ?: return error(401, "unauthorized", "Jeton inconnu : ré-appairez l'appareil.")
        if (record.isExpired(now)) {
            storage.revokeToken(record.hash)
            return error(401, "token_expired", "Jeton expiré : ré-appairez l'appareil.")
        }
        storage.touchToken(record.hash, now)
        return null
    }

    private fun error(status: Int, code: String, message: String): HttpResponse {
        val payload = LinkError(error = code, message = message)
        return HttpResponse.json(status, LinkJson.encodeToString(LinkError.serializer(), payload))
    }

    private inline fun <reified T> HttpRequest.readJson(): T? = runCatching {
        val bytes = body.readNBytes(MAX_JSON_BODY)
        LinkJson.decodeFromString<T>(String(bytes, Charsets.UTF_8))
    }.getOrNull()

    companion object {
        const val PAIRING_TTL_MS = 120_000L
        const val MAX_PIN_ATTEMPTS = 5
        private const val MAX_JSON_BODY = 64 * 1024

        /** Rejects path traversal, control characters and empty names. */
        fun sanitizeFileName(raw: String): String? {
            val name = raw.trim().substringAfterLast('/').substringAfterLast('\\')
            if (name.isEmpty() || name.length > 120) return null
            if (name.any { it.isISOControl() }) return null
            if (name == "." || name == "..") return null
            return name
        }

        fun fileSize(file: File): Long = if (file.exists()) file.length() else 0L
    }
}
