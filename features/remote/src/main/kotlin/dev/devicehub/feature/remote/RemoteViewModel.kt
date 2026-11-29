package dev.devicehub.feature.remote

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.connector.capabilityInfo
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.usecase.ObserveDeviceUseCase
import dev.devicehub.domain.usecase.SendRemoteKeyUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RemoteUiState(
    val device: Device? = null,
    val supportsRemote: Boolean = false,
    val limitation: String? = null,
    val sending: Boolean = false,
    val lastKey: RemoteKey? = null,
    val sentCount: Int = 0,
    val error: String? = null,
)

@HiltViewModel
class RemoteViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeDevice: ObserveDeviceUseCase,
    private val sendRemoteKey: SendRemoteKeyUseCase,
    registry: DeviceConnectorRegistry,
) : ViewModel() {

    private val deviceId: String = checkNotNull(savedStateHandle["deviceId"])
    private val connectorInfo = observeDevice(deviceId).map { device ->
        device?.let { registry.forDevice(it)?.capabilityInfo() }
    }

    private val local = MutableStateFlow(LocalState())

    val state: StateFlow<RemoteUiState> = combine(
        observeDevice(deviceId),
        connectorInfo,
        local,
    ) { device, info, localState ->
        RemoteUiState(
            device = device,
            supportsRemote = info?.canRemote == true,
            limitation = info?.knownLimitation,
            sending = localState.sending,
            lastKey = localState.lastKey,
            sentCount = localState.sentCount,
            error = localState.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RemoteUiState())

    fun send(key: RemoteKey) {
        if (local.value.sending) return
        viewModelScope.launch {
            local.value = local.value.copy(sending = true, error = null)
            sendRemoteKey(deviceId, key)
                .onSuccess {
                    local.value = local.value.copy(
                        sending = false,
                        lastKey = key,
                        sentCount = local.value.sentCount + 1,
                    )
                }
                .onFailure { failure ->
                    local.value = local.value.copy(
                        sending = false,
                        error = failure.message ?: "Commande refusée.",
                    )
                }
        }
    }

    fun clearError() {
        local.value = local.value.copy(error = null)
    }

    private data class LocalState(
        val sending: Boolean = false,
        val lastKey: RemoteKey? = null,
        val sentCount: Int = 0,
        val error: String? = null,
    )
}
