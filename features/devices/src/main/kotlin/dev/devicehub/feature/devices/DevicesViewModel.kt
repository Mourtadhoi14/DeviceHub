package dev.devicehub.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.Platform
import dev.devicehub.domain.usecase.AddDeviceByAddressUseCase
import dev.devicehub.domain.usecase.ObserveDevicesUseCase
import dev.devicehub.domain.usecase.ToggleFavoriteUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DeviceFilter { ALL, FAVORITES, ONLINE, UNPAIRED }

data class DevicesUiState(
    val devices: List<Device> = emptyList(),
    val filtered: List<Device> = emptyList(),
    val query: String = "",
    val filter: DeviceFilter = DeviceFilter.ALL,
    val platformFilter: Platform? = null,
    val adding: Boolean = false,
    val message: String? = null,
) {
    val availablePlatforms: List<Platform>
        get() = devices.map { it.platform }.distinct().sortedBy { it.name }
}

@HiltViewModel
class DevicesViewModel @Inject constructor(
    observeDevices: ObserveDevicesUseCase,
    private val toggleFavorite: ToggleFavoriteUseCase,
    private val addDeviceByAddress: AddDeviceByAddressUseCase,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(DeviceFilter.ALL)
    private val platformFilter = MutableStateFlow<Platform?>(null)
    private val adding = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<DevicesUiState> = combine(
        observeDevices(),
        query,
        combine(filter, platformFilter, adding, message) { f, p, a, m -> Meta(f, p, a, m) },
    ) { devices, text, meta ->
        val filtered = devices
            .filter { device ->
                text.isBlank() ||
                    device.name.contains(text, ignoreCase = true) ||
                    device.host.contains(text, ignoreCase = true) ||
                    device.category.name.contains(text, ignoreCase = true)
            }
            .filter { device ->
                when (meta.filter) {
                    DeviceFilter.ALL -> true
                    DeviceFilter.FAVORITES -> device.isFavorite
                    DeviceFilter.ONLINE -> device.isOnline
                    DeviceFilter.UNPAIRED -> !device.isPaired
                }
            }
            .filter { device -> meta.platform == null || device.platform == meta.platform }
            .sortedWith(
                compareByDescending<Device> { it.isFavorite }
                    .thenByDescending { it.isOnline }
                    .thenBy { it.name.lowercase() },
            )
        DevicesUiState(
            devices = devices,
            filtered = filtered,
            query = text,
            filter = meta.filter,
            platformFilter = meta.platform,
            adding = meta.adding,
            message = meta.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DevicesUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    fun setFilter(value: DeviceFilter) {
        filter.value = value
    }

    fun setPlatform(value: Platform?) {
        platformFilter.value = value
    }

    fun favorite(device: Device) {
        viewModelScope.launch { toggleFavorite(device) }
    }

    fun addByAddress(host: String, port: Int) {
        if (adding.value) return
        viewModelScope.launch {
            adding.value = true
            message.value = null
            addDeviceByAddress(host, port)
                .onSuccess { message.value = "« ${it.name} » ajouté. Appairez-le pour le contrôler." }
                .onFailure { failure ->
                    message.value = "Ajout impossible : ${failure.message ?: "agent injoignable"}"
                }
            adding.value = false
        }
    }

    fun dismissMessage() {
        message.value = null
    }

    private data class Meta(
        val filter: DeviceFilter,
        val platform: Platform?,
        val adding: Boolean,
        val message: String?,
    )
}
