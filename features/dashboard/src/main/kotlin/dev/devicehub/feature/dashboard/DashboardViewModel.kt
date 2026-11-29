package dev.devicehub.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.devicehub.domain.discovery.DiscoveryState
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.NetworkSnapshot
import dev.devicehub.domain.usecase.GetNetworkSnapshotUseCase
import dev.devicehub.domain.usecase.ObserveDevicesUseCase
import dev.devicehub.domain.usecase.ObserveDiscoveryStateUseCase
import dev.devicehub.domain.usecase.ObserveHistoryUseCase
import dev.devicehub.domain.usecase.ObserveSettingsUseCase
import dev.devicehub.domain.usecase.ScanNetworkUseCase
import dev.devicehub.domain.usecase.ToggleFavoriteUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val devices: List<Device> = emptyList(),
    val favorites: List<Device> = emptyList(),
    val onlineDevices: List<Device> = emptyList(),
    val recentEvents: List<DeviceEvent> = emptyList(),
    val discovery: DiscoveryState = DiscoveryState(),
    val network: NetworkSnapshot? = null,
    val discoveryEnabled: Boolean = true,
    val scanning: Boolean = false,
    val message: String? = null,
) {
    val onlineCount: Int get() = devices.count { it.isOnline }
    val pairedCount: Int get() = devices.count { it.isPaired }
    val favoriteCount: Int get() = devices.count { it.isFavorite }
    val isEmpty: Boolean get() = devices.isEmpty()
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    observeDevices: ObserveDevicesUseCase,
    observeHistory: ObserveHistoryUseCase,
    observeDiscoveryState: ObserveDiscoveryStateUseCase,
    observeSettings: ObserveSettingsUseCase,
    private val scanNetwork: ScanNetworkUseCase,
    private val getNetworkSnapshot: GetNetworkSnapshotUseCase,
    private val toggleFavorite: ToggleFavoriteUseCase,
) : ViewModel() {

    private val scanning = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val network = MutableStateFlow<NetworkSnapshot?>(null)

    val state: StateFlow<DashboardUiState> = combine(
        observeDevices(),
        observeHistory(12),
        observeDiscoveryState(),
        observeSettings(),
        combine(scanning, message, network) { isScanning, note, snapshot ->
            Triple(isScanning, note, snapshot)
        },
    ) { devices, history, discovery, settings, meta ->
        val (isScanning, note, snapshot) = meta
        DashboardUiState(
            devices = devices,
            favorites = devices.filter { it.isFavorite },
            onlineDevices = devices.filter { it.isOnline },
            recentEvents = history,
            discovery = discovery,
            network = snapshot,
            discoveryEnabled = settings.discoveryEnabled,
            scanning = isScanning,
            message = note,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    init {
        refreshNetwork()
    }

    fun scan() {
        if (scanning.value) return
        viewModelScope.launch {
            scanning.value = true
            message.value = null
            scanNetwork()
                .onSuccess { found ->
                    message.value = if (found.isEmpty()) {
                        "Aucun agent DeviceHub trouvé sur ce réseau."
                    } else {
                        "${found.size} appareil(s) DeviceHub détecté(s)."
                    }
                    refreshNetwork()
                }
                .onFailure { message.value = it.message ?: "Scan impossible." }
            scanning.value = false
        }
    }

    fun favorite(device: Device) {
        viewModelScope.launch { toggleFavorite(device) }
    }

    fun dismissMessage() {
        message.value = null
    }

    private fun refreshNetwork() {
        viewModelScope.launch {
            network.value = runCatching { getNetworkSnapshot() }.getOrNull()
        }
    }
}
