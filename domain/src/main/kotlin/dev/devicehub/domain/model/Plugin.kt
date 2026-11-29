package dev.devicehub.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class PluginActionType {
    /** POST a JSON payload describing the event to a user-provided URL. */
    WEBHOOK,

    /** Open a URL (documentation, vendor console, ...) in the browser. */
    OPEN_URL,
}

@Serializable
data class PluginAction(
    val id: String,
    val label: String,
    val type: String,
    @SerialName("url_template") val urlTemplate: String,
    @SerialName("requires_paired_device") val requiresPairedDevice: Boolean = false,
) {
    val actionType: PluginActionType?
        get() = when (type.lowercase()) {
            "webhook" -> PluginActionType.WEBHOOK
            "open_url", "openurl" -> PluginActionType.OPEN_URL
            else -> null
        }
}

@Serializable
data class PluginDeviceMatch(
    val platforms: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
)

/**
 * Declarative plugin manifest. DeviceHub plugins are data-only: they can expose actions
 * (webhook/open URL) against devices, they cannot ship executable code. This keeps the app
 * safe and reviewable while still allowing community integrations.
 */
@Serializable
data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val author: String = "unknown",
    val description: String = "",
    val actions: List<PluginAction> = emptyList(),
    @SerialName("device_match") val deviceMatch: PluginDeviceMatch? = null,
)

data class PluginRecord(
    val manifest: PluginManifest,
    val source: String,
    val enabled: Boolean = true,
    val error: String? = null,
) {
    fun matches(device: Device): Boolean {
        val match = manifest.deviceMatch ?: return true
        val platformOk = match.platforms.isEmpty() ||
            match.platforms.any { it.equals(device.platform.name, ignoreCase = true) }
        val categoryOk = match.categories.isEmpty() ||
            match.categories.any { it.equals(device.category.name, ignoreCase = true) }
        return platformOk && categoryOk
    }
}

object PluginManifestCodec {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(manifest: PluginManifest): String = json.encodeToString(PluginManifest.serializer(), manifest)

    fun decode(raw: String): Result<PluginManifest> = runCatching {
        json.decodeFromString(PluginManifest.serializer(), raw)
    }
}

object PluginManifestValidator {
    private val idPattern = Regex("^[a-z0-9][a-z0-9._-]{2,63}$")

    fun validate(manifest: PluginManifest): List<String> = buildList {
        if (!idPattern.matches(manifest.id)) {
            add("Identifiant invalide : minuscules, chiffres, points, tirets (3 à 64 caractères).")
        }
        if (manifest.name.isBlank()) add("Le nom du plugin est obligatoire.")
        if (manifest.version.isBlank()) add("La version du plugin est obligatoire.")
        manifest.actions.forEachIndexed { index, action ->
            if (action.id.isBlank()) add("Action #${index + 1} : identifiant vide.")
            if (action.label.isBlank()) add("Action #${index + 1} : libellé vide.")
            if (action.actionType == null) {
                add("Action #${index + 1} : type inconnu « ${action.type} » (attendu : webhook ou open_url).")
            }
            if (!action.urlTemplate.startsWith("http://") && !action.urlTemplate.startsWith("https://")) {
                add("Action #${index + 1} : l'URL doit commencer par http:// ou https://.")
            }
        }
        if (manifest.actions.isEmpty()) add("Le plugin ne déclare aucune action.")
    }

    fun validate(raw: String): Result<PluginManifest> =
        PluginManifestCodec.decode(raw).mapCatching { manifest ->
            val errors = validate(manifest)
            require(errors.isEmpty()) { errors.joinToString(" ") }
            manifest
        }
}
