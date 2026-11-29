package dev.devicehub.core.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.devicehub.domain.model.AppSettings
import dev.devicehub.domain.model.ThemeMode
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore("devicehub_settings")

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val theme = stringPreferencesKey("theme_mode")
        val discovery = booleanPreferencesKey("discovery_enabled")
        val serverEnabled = booleanPreferencesKey("companion_enabled")
        val serverPort = intPreferencesKey("companion_port")
        val retainDays = intPreferencesKey("retain_history_days")
        val autoConnect = booleanPreferencesKey("auto_connect")
        val diagnosticsInterval = intPreferencesKey("diagnostics_interval_seconds")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.theme] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
            discoveryEnabled = prefs[Keys.discovery] ?: true,
            companionServerEnabled = prefs[Keys.serverEnabled] ?: false,
            companionServerPort = prefs[Keys.serverPort] ?: 8787,
            retainHistoryDays = prefs[Keys.retainDays] ?: 30,
            autoConnectToPairedDevices = prefs[Keys.autoConnect] ?: true,
            diagnosticsIntervalSeconds = prefs[Keys.diagnosticsInterval] ?: 120,
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = AppSettings(
                themeMode = runCatching {
                    ThemeMode.valueOf(prefs[Keys.theme] ?: ThemeMode.SYSTEM.name)
                }.getOrDefault(ThemeMode.SYSTEM),
                discoveryEnabled = prefs[Keys.discovery] ?: true,
                companionServerEnabled = prefs[Keys.serverEnabled] ?: false,
                companionServerPort = prefs[Keys.serverPort] ?: 8787,
                retainHistoryDays = prefs[Keys.retainDays] ?: 30,
                autoConnectToPairedDevices = prefs[Keys.autoConnect] ?: true,
                diagnosticsIntervalSeconds = prefs[Keys.diagnosticsInterval] ?: 120,
            )
            val updated = transform(current)
            prefs[Keys.theme] = updated.themeMode.name
            prefs[Keys.discovery] = updated.discoveryEnabled
            prefs[Keys.serverEnabled] = updated.companionServerEnabled
            prefs[Keys.serverPort] = updated.companionServerPort.coerceIn(1024, 65535)
            prefs[Keys.retainDays] = updated.retainHistoryDays.coerceIn(1, 365)
            prefs[Keys.autoConnect] = updated.autoConnectToPairedDevices
            prefs[Keys.diagnosticsInterval] = updated.diagnosticsIntervalSeconds.coerceIn(30, 3600)
        }
    }
}
