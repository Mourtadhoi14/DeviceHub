package dev.devicehub.feature.devices

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.connector.capabilityInfo
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.PairingChallenge
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import dev.devicehub.domain.usecase.ConfirmPairingUseCase
import dev.devicehub.domain.usecase.DeleteDeviceUseCase
import dev.devicehub.domain.usecase.ObserveDeviceUseCase
import dev.devicehub.domain.usecase.ObserveHistoryUseCase
import dev.devicehub.domain.usecase.RenameDeviceUseCase
import dev.devicehub.domain.usecase.RequestPairingUseCase
import dev.devicehub.domain.usecase.SendFileUseCase
import dev.devicehub.domain.usecase.SetDeviceCategoryUseCase
import dev.devicehub.domain.usecase.ToggleFavoriteUseCase
import dev.devicehub.domain.usecase.UnpairDeviceUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DeviceDetailUiState(
    val device: Device? = null,
    val history: List<DeviceEvent> = emptyList(),
    val challenge: PairingChallenge? = null,
    val limitation: String? = null,
    val supportsRemote: Boolean = false,
    val supportsTransfer: Boolean = false,
    val supportsPairing: Boolean = false,
    val busy: Boolean = false,
    val transfer: TransferState? = null,
    val message: String? = null,
    val deleted: Boolean = false,
)

@HiltViewModel
class DeviceDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeDevice: ObserveDeviceUseCase,
    observeHistory: ObserveHistoryUseCase,
    private val registry: DeviceConnectorRegistry,
    private val requestPairing: RequestPairingUseCase,
    private val confirmPairing: ConfirmPairingUseCase,
    private val unpair: UnpairDeviceUseCase,
    private val rename: RenameDeviceUseCase,
    private val setCategory: SetDeviceCategoryUseCase,
    private val toggleFavorite: ToggleFavoriteUseCase,
    private val deleteDevice: DeleteDeviceUseCase,
    private val sendFile: SendFileUseCase,
) : ViewModel() {

    private val deviceId: String = checkNotNull(savedStateHandle["deviceId"]) {
        "deviceId manquant dans la route"
    }

    private val challenge = MutableStateFlow<PairingChallenge?>(null)
    private val busy = MutableStateFlow(false)
    private val transfer = MutableStateFlow<TransferState?>(null)
    private val message = MutableStateFlow<String?>(null)
    private val deleted = MutableStateFlow(false)

    val state: StateFlow<DeviceDetailUiState> = combine(
        observeDevice(deviceId),
        observeHistory(50),
        challenge,
        combine(busy, transfer, message, deleted) { b, t, m, d -> Meta(b, t, m, d) },
    ) { device, events, activeChallenge, meta ->
        val connector = device?.let { registry.forDevice(it) }
        val info = connector?.capabilityInfo()
        DeviceDetailUiState(
            device = device,
            history = events.filter { it.deviceId == deviceId },
            challenge = activeChallenge,
            limitation = info?.knownLimitation,
            supportsRemote = info?.canRemote == true,
            supportsTransfer = info?.canTransfer == true,
            supportsPairing = info?.canPair == true,
            busy = meta.busy,
            transfer = meta.transfer,
            message = meta.message,
            deleted = meta.deleted,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeviceDetailUiState())

    fun requestPairing() {
        viewModelScope.launch {
            busy.value = true
            message.value = null
            requestPairing(deviceId)
                .onSuccess { challenge.value = it }
                .onFailure { message.value = it.message ?: "Demande d'appairage impossible." }
            busy.value = false
        }
    }

    fun confirmPairing(pin: String) {
        val active = challenge.value ?: return
        viewModelScope.launch {
            busy.value = true
            message.value = null
            confirmPairing(deviceId, active.pairingId, pin)
                .onSuccess {
                    challenge.value = null
                    message.value = "Appairage réussi. Jeton stocké dans le Keystore."
                }
                .onFailure { message.value = it.message ?: "Code PIN refusé." }
            busy.value = false
        }
    }

    fun cancelPairing() {
        challenge.value = null
    }

    fun unpair() {
        viewModelScope.launch {
            unpair(deviceId)
            message.value = "Appareil dissocié et jeton supprimé."
        }
    }

    fun rename(name: String) {
        viewModelScope.launch {
            rename(deviceId, name)
                .onSuccess { message.value = "Nom mis à jour." }
                .onFailure { message.value = it.message }
        }
    }

    fun setCategory(category: DeviceCategory) {
        viewModelScope.launch { setCategory(deviceId, category) }
    }

    fun toggleFavorite() {
        val device = state.value.device ?: return
        viewModelScope.launch { toggleFavorite(device) }
    }

    fun delete() {
        viewModelScope.launch {
            deleteDevice(deviceId)
                .onSuccess { deleted.value = true }
                .onFailure { message.value = it.message }
        }
    }

    fun sendFile(payload: TransferPayload) {
        viewModelScope.launch {
            transfer.value = TransferState.InProgress(0, payload.sizeBytes)
            sendFile(deviceId, payload).collect { transfer.value = it }
        }
    }

    fun clearTransfer() {
        transfer.value = null
    }

    fun dismissMessage() {
        message.value = null
    }

    private data class Meta(
        val busy: Boolean,
        val transfer: TransferState?,
        val message: String?,
        val deleted: Boolean,
    )
}
