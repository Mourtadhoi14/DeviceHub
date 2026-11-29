package dev.devicehub.data.repository

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.devicehub.core.database.PluginDao
import dev.devicehub.core.database.PluginEntity
import dev.devicehub.core.di.IoDispatcher
import dev.devicehub.data.mapper.EntityMappers.toDomain
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.PluginAction
import dev.devicehub.domain.model.PluginActionType
import dev.devicehub.domain.model.PluginManifest
import dev.devicehub.domain.model.PluginManifestCodec
import dev.devicehub.domain.model.PluginManifestValidator
import dev.devicehub.domain.model.PluginRecord
import dev.devicehub.domain.repository.PluginRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Declarative plugin storage and execution. Manifests are JSON files under
 * `files/plugins`; they can only trigger webhooks or open URLs. No arbitrary code is loaded,
 * which is a deliberate security property of this MVP (see docs/LIMITATIONS.md).
 */
@Singleton
class PluginRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: PluginDao,
    private val http: OkHttpClient,
    private val json: Json,
    @IoDispatcher private val io: CoroutineDispatcher,
) : PluginRepository {

    override fun observePlugins(): Flow<List<PluginRecord>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }.flowOn(io)

    override suspend fun refresh(): Unit = withContext(io) {
        val directory = pluginDir()
        if (!directory.exists()) {
            directory.mkdirs()
            return@withContext
        }
        directory.listFiles { file -> file.isFile && file.extension == "json" }.orEmpty().forEach { file ->
            val raw = runCatching { file.readText() }.getOrElse {
                Log.w(TAG, "Lecture impossible de ${file.name}: ${it.message}")
                return@forEach
            }
            val decoded = PluginManifestValidator.validate(raw)
            val manifest = decoded.getOrNull()
            if (manifest != null) {
                dao.upsert(
                    PluginEntity(
                        id = manifest.id,
                        name = manifest.name,
                        version = manifest.version,
                        author = manifest.author,
                        description = manifest.description,
                        manifestJson = raw,
                        source = file.name,
                        enabled = dao.byId(manifest.id)?.enabled ?: true,
                        installedAt = System.currentTimeMillis(),
                        error = null,
                    ),
                )
            } else {
                Log.w(TAG, "Plugin invalide ${file.name}: ${decoded.exceptionOrNull()?.message}")
            }
        }
    }

    override suspend fun installFromJson(raw: String): Result<PluginRecord> = withContext(io) {
        runCatching {
            val manifest = PluginManifestValidator.validate(raw).getOrThrow()
            val directory = pluginDir()
            if (!directory.exists()) directory.mkdirs()
            File(directory, "${manifest.id}.json").writeText(PluginManifestCodec.encode(manifest))
            val entity = PluginEntity(
                id = manifest.id,
                name = manifest.name,
                version = manifest.version,
                author = manifest.author,
                description = manifest.description,
                manifestJson = PluginManifestCodec.encode(manifest),
                source = "${manifest.id}.json",
                enabled = true,
                installedAt = System.currentTimeMillis(),
                error = null,
            )
            dao.upsert(entity)
            entity.toDomain()
        }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean): Unit = withContext(io) {
        dao.setEnabled(id, enabled)
    }

    override suspend fun remove(id: String): Unit = withContext(io) {
        File(pluginDir(), "$id.json").delete()
        dao.delete(id)
    }

    override suspend fun execute(pluginId: String, actionId: String, device: Device?): Result<String> =
        withContext(io) {
            runCatching {
                val entity = dao.byId(pluginId) ?: error("Plugin introuvable.")
                require(entity.enabled) { "Ce plugin est désactivé." }
                val manifest = PluginManifestCodec.decode(entity.manifestJson).getOrThrow()
                val action = manifest.actions.firstOrNull { it.id == actionId }
                    ?: error("Action « $actionId » absente du plugin.")
                if (action.requiresPairedDevice && device?.isPaired != true) {
                    error("Cette action nécessite un appareil appairé.")
                }
                when (action.actionType) {
                    PluginActionType.OPEN_URL -> {
                        val url = resolveUrl(action, manifest, device)
                        "Ouvrir $url"
                    }

                    PluginActionType.WEBHOOK -> {
                        val url = resolveUrl(action, manifest, device)
                        val payload = buildJsonObject {
                            put("plugin", manifest.id)
                            put("action", action.id)
                            put("deviceId", device?.id)
                            put("deviceName", device?.name)
                            put("host", device?.host)
                            put("platform", device?.platform?.name)
                            put("timestamp", System.currentTimeMillis())
                        }.toString()
                        val request = Request.Builder()
                            .url(url)
                            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                            .build()
                        http.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) error("Webhook HTTP ${response.code}.")
                        }
                        "Webhook envoyé (HTTP ${'2'}xx)."
                    }

                    null -> error("Type d'action inconnu « ${action.type} ».")
                }
            }
        }

    override suspend fun importSamplePlugin(): Result<PluginRecord> = installFromJson(SAMPLE_PLUGIN)

    private fun pluginDir(): File = File(context.filesDir, "plugins")

    override fun pluginDirectory(): String = pluginDir().absolutePath

    private fun resolveUrl(action: PluginAction, manifest: PluginManifest, device: Device?): String {
        val base = action.urlTemplate
            .replace("{deviceId}", device?.id.orEmpty())
            .replace("{host}", device?.host.orEmpty())
            .replace("{platform}", device?.platform?.name?.lowercase().orEmpty())
            .replace("{pluginId}", manifest.id)
        require(base.startsWith("http://") || base.startsWith("https://")) {
            "URL non HTTP après substitution : $base"
        }
        return base
    }

    private companion object {
        const val TAG = "DeviceHubPlugins"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val SAMPLE_PLUGIN = """
            {
              "id": "devicehub.adb-reference",
              "name": "Référence ADB",
              "version": "1.0.0",
              "author": "DeviceHub",
              "description": "Exemple de plugin déclaratif : ouvre la documentation officielle ADB pour un appareil Android.",
              "device_match": { "platforms": ["ANDROID", "ANDROID_TV"] },
              "actions": [
                {
                  "id": "open-adb-docs",
                  "label": "Documentation ADB",
                  "type": "open_url",
                  "url_template": "https://developer.android.com/tools/adb",
                  "requires_paired_device": false
                }
              ]
            }
        """.trimIndent()
    }
}
