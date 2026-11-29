package dev.devicehub.core.util

import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.PairingState
import dev.devicehub.domain.model.Platform
import dev.devicehub.domain.model.Reachability
import dev.devicehub.domain.model.ThemeMode
import java.util.Locale

object Formatters {

    fun relativeTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        if (timestamp <= 0L) return "jamais"
        val delta = (now - timestamp).coerceAtLeast(0L)
        val seconds = delta / 1000
        return when {
            seconds < 10 -> "à l'instant"
            seconds < 60 -> "il y a ${seconds} s"
            seconds < 3600 -> "il y a ${seconds / 60} min"
            seconds < 86_400 -> "il y a ${seconds / 3600} h"
            seconds < 7 * 86_400 -> "il y a ${seconds / 86_400} j"
            else -> java.text.SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(java.util.Date(timestamp))
        }
    }

    fun clock(timestamp: Long): String =
        java.text.SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(java.util.Date(timestamp))

    fun latency(value: Long?): String = if (value == null) "—" else "$value ms"

    fun bytes(value: Long): String {
        if (value < 1024) return "$value o"
        val units = listOf("ko", "Mo", "Go", "To")
        var size = value.toDouble() / 1024
        var index = 0
        while (size >= 1024 && index < units.lastIndex) {
            size /= 1024
            index++
        }
        return String.format(Locale.FRANCE, "%.1f %s", size, units[index])
    }

    fun platformLabel(platform: Platform): String = when (platform) {
        Platform.ANDROID -> "Android"
        Platform.ANDROID_TV -> "Android TV"
        Platform.WINDOWS -> "Windows"
        Platform.LINUX -> "Linux"
        Platform.PLAYSTATION -> "PlayStation"
        Platform.UNKNOWN -> "Inconnu"
    }

    fun categoryLabel(category: DeviceCategory): String = when (category) {
        DeviceCategory.COMPUTER -> "Ordinateur"
        DeviceCategory.TV -> "Télévision"
        DeviceCategory.CONSOLE -> "Console"
        DeviceCategory.PHONE -> "Téléphone"
        DeviceCategory.SERVER -> "Serveur"
        DeviceCategory.OTHER -> "Autre"
    }

    fun capabilityLabel(capability: DeviceCapability): String = when (capability) {
        DeviceCapability.REMOTE_CONTROL -> "Télécommande"
        DeviceCapability.FILE_TRANSFER -> "Transfert de fichiers"
        DeviceCapability.HEALTH_CHECK -> "Diagnostic"
    }

    fun pairingLabel(state: PairingState): String = when (state) {
        PairingState.UNPAIRED -> "Non appairé"
        PairingState.PAIRING -> "Appairage en cours"
        PairingState.PAIRED -> "Appairé"
        PairingState.REJECTED -> "Appairage refusé"
    }

    fun reachabilityLabel(reachability: Reachability): String = when (reachability) {
        Reachability.ONLINE -> "En ligne"
        Reachability.OFFLINE -> "Hors ligne"
        Reachability.UNKNOWN -> "État inconnu"
    }

    fun themeLabel(mode: ThemeMode): String = when (mode) {
        ThemeMode.SYSTEM -> "Système"
        ThemeMode.LIGHT -> "Clair"
        ThemeMode.DARK -> "Sombre"
    }
}
