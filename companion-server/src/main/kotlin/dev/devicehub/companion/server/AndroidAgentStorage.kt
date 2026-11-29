package dev.devicehub.companion.server

import android.content.Context
import dev.devicehub.companion.agent.AgentStorage
import java.io.File
import java.util.UUID

/**
 * Android storage for the companion server:
 *  - issued token digests live in private SharedPreferences (never the raw token);
 *  - received files are written under `files/received`, with collision-safe names.
 */
class AndroidAgentStorage(context: Context) : AgentStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val receivedDirectory: File =
        File(context.applicationContext.filesDir, "received").apply { mkdirs() }

    override fun storeTokenHash(hash: String) {
        prefs.edit().putBoolean("token_$hash", true).apply()
    }

    override fun hasTokenHash(hash: String): Boolean = prefs.getBoolean("token_$hash", false)

    override fun saveReceivedFile(fileName: String, content: ByteArray, senderId: String?): Long {
        receivedDirectory.mkdirs()
        val target = uniqueFile(receivedDirectory, fileName)
        target.writeBytes(content)
        return content.size.toLong()
    }

    override fun receivedFileCount(): Int =
        receivedDirectory.listFiles { file -> file.isFile }?.size ?: 0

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
    }
}
