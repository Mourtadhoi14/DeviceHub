package dev.devicehub.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.devicehub.domain.repository.DeviceTokenStore
import dev.devicehub.domain.security.PairingTokens
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Stores per-device bearer tokens encrypted with a non-exportable AES-256-GCM key held by the
 * Android Keystore. Tokens are never written to the Room database, logs or preferences in clear.
 *
 * The entry also carries its expiry, so a token the receiver will refuse is never presented:
 * [tokenFor] returns `null` once the token is within [PairingTokens.CLIENT_EXPIRY_MARGIN_MS] of
 * its hard expiry, and the user re-pairs instead.
 */
@Singleton
class TokenVault @Inject constructor(
    @ApplicationContext context: Context,
) : DeviceTokenStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override suspend fun putToken(deviceId: String, token: String, expiresAt: Long) =
        withContext(Dispatchers.IO) {
            val entry = VaultEntry(
                token = token,
                issuedAt = System.currentTimeMillis(),
                expiresAt = expiresAt,
            )
            val plaintext = json.encodeToString(VaultEntry.serializer(), entry)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val payload = Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
            prefs.edit().putString(keyFor(deviceId), payload).apply()
        }

    override suspend fun tokenFor(deviceId: String): String? = withContext(Dispatchers.IO) {
        val entry = readEntry(deviceId) ?: return@withContext null
        val now = System.currentTimeMillis()
        if (now >= entry.expiresAt - PairingTokens.CLIENT_EXPIRY_MARGIN_MS) return@withContext null
        entry.token
    }

    override suspend fun expiresAt(deviceId: String): Long? = withContext(Dispatchers.IO) {
        readEntry(deviceId)?.expiresAt
    }

    override suspend fun remove(deviceId: String) = withContext(Dispatchers.IO) {
        prefs.edit().remove(keyFor(deviceId)).apply()
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        prefs.edit().clear().apply()
    }

    private fun readEntry(deviceId: String): VaultEntry? {
        val payload = prefs.getString(keyFor(deviceId), null) ?: return null
        return runCatching {
            val bytes = Base64.decode(payload, Base64.NO_WRAP)
            if (bytes.size <= IV_BYTES) return@runCatching null
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val ciphertext = bytes.copyOfRange(IV_BYTES, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            json.decodeFromString(VaultEntry.serializer(), plaintext)
        }.getOrNull()
    }

    private fun keyFor(deviceId: String): String = "token_${deviceId.hashCode()}"

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    @Serializable
    private data class VaultEntry(
        val token: String,
        val issuedAt: Long,
        val expiresAt: Long,
    )

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "devicehub_token_vault_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val PREFS_NAME = "devicehub_token_vault"
        val json = Json { ignoreUnknownKeys = true }
    }
}
