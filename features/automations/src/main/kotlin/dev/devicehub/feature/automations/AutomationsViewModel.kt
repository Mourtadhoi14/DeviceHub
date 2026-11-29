package dev.devicehub.feature.automations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationAction
import dev.devicehub.domain.model.AutomationActionType
import dev.devicehub.domain.model.AutomationDraft
import dev.devicehub.domain.model.AutomationTrigger
import dev.devicehub.domain.model.AutomationTriggerType
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.usecase.CreateAutomationUseCase
import dev.devicehub.domain.usecase.DeleteAutomationUseCase
import dev.devicehub.domain.usecase.ObserveAutomationsUseCase
import dev.devicehub.domain.usecase.ObserveDevicesUseCase
import dev.devicehub.domain.usecase.RunAutomationNowUseCase
import dev.devicehub.domain.usecase.SetAutomationEnabledUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AutomationsUiState(
    val automations: List<Automation> = emptyList(),
    val devices: List<Device> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class AutomationsViewModel @Inject constructor(
    observeAutomations: ObserveAutomationsUseCase,
    observeDevices: ObserveDevicesUseCase,
    private val createAutomation: CreateAutomationUseCase,
    private val setEnabled: SetAutomationEnabledUseCase,
    private val deleteAutomation: DeleteAutomationUseCase,
    private val runNow: RunAutomationNowUseCase,
) : ViewModel() {

    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<AutomationsUiState> = combine(
        observeAutomations(),
        observeDevices(),
        combine(busy, message) { b, m -> b to m },
    ) { automations, devices, meta ->
        AutomationsUiState(
            automations = automations,
            devices = devices,
            busy = meta.first,
            message = meta.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationsUiState())

    fun create(draft: AutomationDraft) {
        viewModelScope.launch {
            busy.value = true
            createAutomation(draft)
                .onSuccess { message.value = "Automatisation « ${it.name} » créée." }
                .onFailure { message.value = it.message ?: "Création impossible." }
            busy.value = false
        }
    }

    fun toggle(automation: Automation) {
        viewModelScope.launch { setEnabled(automation.id, !automation.enabled) }
    }

    fun delete(automation: Automation) {
        viewModelScope.launch {
            deleteAutomation(automation.id)
                .onSuccess { message.value = "Automatisation supprimée." }
                .onFailure { message.value = it.message }
        }
    }

    fun runOnce(automation: Automation) {
        viewModelScope.launch {
            runNow(automation)
                .onSuccess { message.value = "« ${automation.name} » exécutée." }
                .onFailure { message.value = "Échec : ${it.message}" }
        }
    }

    fun dismissMessage() {
        message.value = null
    }
}

fun describeTrigger(trigger: AutomationTrigger, devices: List<Device>): String {
    val deviceName = trigger.deviceId?.let { id -> devices.firstOrNull { it.id == id }?.name } ?: "tout appareil"
    return when (trigger.type) {
        AutomationTriggerType.DEVICE_ONLINE -> "Quand $deviceName passe en ligne"
        AutomationTriggerType.DEVICE_OFFLINE -> "Quand $deviceName passe hors ligne"
        AutomationTriggerType.HEALTH_DEGRADED -> "Quand $deviceName répond mal"
        AutomationTriggerType.NEW_DEVICE_DISCOVERED -> "Quand un nouvel appareil est découvert"
    }
}

fun describeAction(action: AutomationAction): String = when (action.type) {
    AutomationActionType.NOTIFY -> "Notification : ${action.message ?: "appareil concerné"}"
    AutomationActionType.WEBHOOK -> "Webhook POST ${action.webhookUrl ?: "(URL manquante)"}"
    AutomationActionType.MARK_FAVORITE -> "Marquer l'appareil en favori"
}
