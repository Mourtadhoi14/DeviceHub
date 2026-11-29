package dev.devicehub.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.devicehub.core.identity.DeviceIdentity
import dev.devicehub.domain.model.AppSettings
import dev.devicehub.domain.model.PluginRecord
import dev.devicehub.domain.model.ThemeMode
import dev.devicehub.domain.repository.CompanionServerController
import dev.devicehub.domain.repository.CompanionServerInfo
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.usecase.ClearHistoryUseCase
import dev.devicehub.domain.usecase.ExecutePluginActionUseCase
import dev.devicehub.domain.usecase.GetTransferStorageUseCase
import dev.devicehub.domain.usecase.ImportSamplePluginUseCase
import dev.devicehub.domain.usecase.InstallPluginUseCase
import dev.devicehub.domain.usecase.ObservePluginsUseCase
import dev.devicehub.domain.usecase.ObserveSettingsUseCase
import dev.devicehub.domain.usecase.RefreshPluginsUseCase
import dev.devicehub.domain.usecase.SetPluginEnabledUseCase
import dev.devicehub.domain.usecase.UpdateSettingsUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val plugins: List<PluginRecord> = emptyList(),
    val server: CompanionServerInfo = CompanionServerInfo(),
    val deviceName: String = "",
    val receivedStorage: String = "",
    val pluginDirectory: String = "",
    val busy: Boolean = false,
    val message: String? = null,
    val openUrl: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    observeSettings: ObserveSettingsUseCase,
    private val updateSettings: UpdateSettingsUseCase,
    observePlugins: ObservePluginsUseCase,
    private val refreshPlugins: RefreshPluginsUseCase,
    private val installPluginUseCase: InstallPluginUseCase,
    private val setPluginEnabled: SetPluginEnabledUseCase,
    private val executePluginAction: ExecutePluginActionUseCase,
    private val importSamplePluginUseCase: ImportSamplePluginUseCase,
    private val clearHistoryUseCase: ClearHistoryUseCase,
    private val getTransferStorage: GetTransferStorageUseCase,
    private val deviceRepository: DeviceRepository,
    private val pluginRepository: dev.devicehub.domain.repository.PluginRepository,
    private val identity: DeviceIdentity,
    private val serverController: CompanionServerController,
) : ViewModel() {

    private val local = MutableStateFlow(
        LocalState(
            deviceName = identity.displayName,
            receivedStorage = getTransferStorage(),
            pluginDirectory = pluginRepository.pluginDirectory(),
        ),
    )

    val state: StateFlow<SettingsUiState> = combine(
        observeSettings(),
        observePlugins(),
        combine(serverController.state, local) { server, localState -> server to localState },
    ) { settings, plugins, (server, localState) ->
        SettingsUiState(
            settings = settings,
            plugins = plugins,
            server = server,
            deviceName = localState.deviceName,
            receivedStorage = localState.receivedStorage,
            pluginDirectory = localState.pluginDirectory,
            busy = localState.busy,
            message = localState.message,
            openUrl = localState.openUrl,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        viewModelScope.launch { refreshPlugins() }
    }

    fun setTheme(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    fun setDiscovery(enabled: Boolean) = update { it.copy(discoveryEnabled = enabled) }

    fun setRetention(days: Int) = update { it.copy(retainHistoryDays = days.coerceIn(1, 365)) }

    fun setAutoConnect(enabled: Boolean) = update { it.copy(autoConnectToPairedDevices = enabled) }

    fun setDeviceName(name: String) {
        local.value = local.value.copy(deviceName = name.take(60))
    }

    fun saveDeviceName() {
        val name = local.value.deviceName.trim()
        if (name.isEmpty()) {
            local.value = local.value.copy(message = "Le nom de l'appareil ne peut pas être vide.")
            return
        }
        identity.displayName = name
        local.value = local.value.copy(message = "Nom de cet appareil mis à jour : $name")
    }

    fun startServer() {
        serverController.start(state.value.settings.companionServerPort)
    }

    fun stopServer() {
        serverController.stop()
    }

    fun toggleServer(enabled: Boolean) {
        if (enabled) {
            serverController.start(state.value.settings.companionServerPort)
        } else {
            serverController.stop()
        }
        update { it.copy(companionServerEnabled = enabled) }
    }

    fun acknowledgePairing() {
        serverController.acknowledgePairing()
    }

    fun refreshPairings() = serverController.refreshPairings()

    fun revokePairings() {
        val revoked = serverController.revokeAllPairings()
        local.value = local.value.copy(
            message = if (revoked == 0) {
                "Aucun appairage actif à révoquer."
            } else {
                "$revoked appairage(s) révoqué(s) : ces appareils devront resaisir un PIN."
            },
        )
    }

    fun installPlugin(rawJson: String) {
        viewModelScope.launch {
            local.value = local.value.copy(busy = true)
            installPluginUseCase(rawJson)
                .onSuccess { local.value = local.value.copy(message = "Plugin « ${it.manifest.name} » installé.") }
                .onFailure { local.value = local.value.copy(message = "Plugin refusé : ${it.message}") }
            local.value = local.value.copy(busy = false)
        }
    }

    fun importSample() {
        viewModelScope.launch {
            importSamplePluginUseCase()
                .onSuccess { local.value = local.value.copy(message = "Plugin d'exemple importé.") }
                .onFailure { local.value = local.value.copy(message = "Import impossible : ${it.message}") }
        }
    }

    fun togglePlugin(record: PluginRecord, enabled: Boolean) {
        viewModelScope.launch {
            setPluginEnabled(record.manifest.id, enabled)
                .onFailure { local.value = local.value.copy(message = "Modification impossible : ${it.message}") }
        }
    }

    fun runPluginAction(record: PluginRecord, actionId: String) {
        viewModelScope.launch {
            executePluginAction(record.manifest.id, actionId, null)
                .onSuccess { result ->
                    val url = result.removePrefix("Ouvrir ").takeIf { it.startsWith("http") }
                    local.value = local.value.copy(
                        message = if (url == null) result else "Action exécutée.",
                        openUrl = url,
                    )
                }
                .onFailure { local.value = local.value.copy(message = "Action impossible : ${it.message}") }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            clearHistoryUseCase()
                .onSuccess { local.value = local.value.copy(message = "Historique effacé.") }
                .onFailure { local.value = local.value.copy(message = "Échec : ${it.message}") }
        }
    }

    fun applyRetentionNow() {
        viewModelScope.launch {
            val days = state.value.settings.retainHistoryDays
            deviceRepository.pruneHistory(days)
            local.value = local.value.copy(message = "Historique purgé au-delà de $days jours.")
        }
    }

    fun consumeUrl() {
        local.value = local.value.copy(openUrl = null)
    }

    fun dismissMessage() {
        local.value = local.value.copy(message = null)
    }

    private fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { updateSettings(transform) }
    }

    private data class LocalState(
        val deviceName: String = "",
        val receivedStorage: String = "",
        val pluginDirectory: String = "",
        val busy: Boolean = false,
        val message: String? = null,
        val openUrl: String? = null,
    )
}
