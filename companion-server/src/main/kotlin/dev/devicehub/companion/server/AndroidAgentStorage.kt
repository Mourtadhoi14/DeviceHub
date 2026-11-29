package dev.devicehub.companion.server

import android.content.Context
import dev.devicehub.companion.agent.AgentStorage
import dev.devicehub.domain.security.AgentToken
import java.io.File
import java.util.UUID
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Android storage for the companion server:
 *  - issued token digests live in private SharedPreferences with their client and expiry
 *    (never the raw token);
 *  - received files are written under `files/received`, with collision-safe names.
 */
class AndroidAgentStorage(context: Context) : AgentStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val receivedDirectory: File =
        File(context.applicationContext.filesDir, "received").apply { mkdirs() }

    private val lock = Any()
    private val serializer = ListSerializer(AgentToken.serializer())

    override fun storeToken(token: AgentToken) = update { current ->
        current.filterNot { it.hash == token.hash } + token
    }

    override fun findToken(hash: String): AgentToken? =
        read().firstOrNull { it.hash == hash }

    override fun touchToken(hash: String, usedAt: Long) = update { current ->
        if (current.none { it.hash == hash }) return@update current
        current.map { if (it.hash == hash) it.copy(lastUsedAt = usedAt) else it }
    }

    override fun revokeToken(hash: String): Int {
        var removed = 0
        update { current ->
            current.filterNot { token ->
                val match = token.hash == hash
                if (match) removed += 1
                match
            }
        }
        return removed
    }

    override fun revokeClient(clientId: String): Int {
        var removed = 0
        update { current ->
            current.filterNot { token ->
                val match = token.clientId == clientId
                if (match) removed += 1
                match
            }
        }
        return removed
    }

    override fun revokeAll(): Int {
        val active = tokens(System.currentTimeMillis()).size
        update { emptyList() }
        return active
    }

    override fun tokens(now: Long): List<AgentToken> = read().filterNot { it.isExpired(now) }

    override fun pruneExpired(now: Long): Int {
        var removed = 0
        update { current ->
            current.filterNot { token ->
                val expired = token.isExpired(now)
                if (expired) removed += 1
                expired
            }
        }
        return removed
    }

    override fun saveReceivedFile(fileName: String, content: ByteArray, senderId: String?): Long {
        receivedDirectory.mkdirs()
        val target = uniqueFile(receivedDirectory, fileName)
        target.writeBytes(content)
        return content.size.toLong()
    }

    override fun receivedFileCount(): Int =
        receivedDirectory.listFiles { file -> file.isFile }?.size ?: 0

    private fun read(): List<AgentToken> = synchronized(lock) {
        val raw = prefs.getString(KEY_TOKENS, null) ?: return@synchronized emptyList()
        runCatching { json.decodeFromString(serializer, raw) }.getOrElse { emptyList() }
    }

    private fun update(transform: (List<AgentToken>) -> List<AgentToken>) = synchronized(lock) {
        val next = transform(read())
        prefs.edit().putString(KEY_TOKENS, json.encodeToString(serializer, next)).apply()
    }

    private fun uniqueFile(directory: File, fileName: String): File {
        val candidate = File(directory, fileName)
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast('.', fileName)
        val extension = fileName.substringAfterLast('.', "")
        return File(
            directory,
            buildString {
                append(base)
                append('-')
                append(UUID.randomUUID().toString().take(6))
                if (extension.isNotEmpty()) {
                    append('.')
                    append(extension)
                }
            },
        )
    }

    private companion object {
        const val PREFS_NAME = "devicehub_agent_tokens"
        const val KEY_TOKENS = "tokens_v2"
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    }
}
