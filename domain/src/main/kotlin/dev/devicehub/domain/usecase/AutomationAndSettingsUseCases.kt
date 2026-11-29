package dev.devicehub.domain.usecase

import dev.devicehub.domain.model.AppSettings
import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationDraft
import dev.devicehub.domain.model.AutomationEvent
import dev.devicehub.domain.model.AutomationExecution
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.PluginRecord
import dev.devicehub.domain.repository.AutomationRepository
import dev.devicehub.domain.repository.PluginRepository
import dev.devicehub.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class ObserveAutomationsUseCase @Inject constructor(private val repository: AutomationRepository) {
    operator fun invoke(): Flow<List<Automation>> = repository.observeAutomations()
}

class CreateAutomationUseCase @Inject constructor(private val repository: AutomationRepository) {
    suspend operator fun invoke(draft: AutomationDraft): Result<Automation> {
        val errors = draft.validate()
        if (errors.isNotEmpty()) return Result.failure(IllegalArgumentException(errors.joinToString("\n")))
        return repository.create(draft)
    }
}

class SetAutomationEnabledUseCase @Inject constructor(private val repository: AutomationRepository) {
    suspend operator fun invoke(id: String, enabled: Boolean): Result<Unit> =
        runCatching { repository.setEnabled(id, enabled) }
}

class DeleteAutomationUseCase @Inject constructor(private val repository: AutomationRepository) {
    suspend operator fun invoke(id: String): Result<Unit> = runCatching { repository.delete(id) }
}

class RunAutomationNowUseCase @Inject constructor(private val repository: AutomationRepository) {
    suspend operator fun invoke(automation: Automation): Result<Unit> = repository.runNow(automation)
}

class DispatchAutomationEventUseCase @Inject constructor(private val repository: AutomationRepository) {
    suspend operator fun invoke(event: AutomationEvent): List<AutomationExecution> = repository.dispatch(event)
}

class ObservePluginsUseCase @Inject constructor(private val repository: PluginRepository) {
    operator fun invoke(): Flow<List<PluginRecord>> = repository.observePlugins()
}

class RefreshPluginsUseCase @Inject constructor(private val repository: PluginRepository) {
    suspend operator fun invoke(): Result<Unit> = runCatching { repository.refresh() }
}

class InstallPluginUseCase @Inject constructor(private val repository: PluginRepository) {
    suspend operator fun invoke(rawJson: String): Result<PluginRecord> = repository.installFromJson(rawJson)
}

class SetPluginEnabledUseCase @Inject constructor(private val repository: PluginRepository) {
    suspend operator fun invoke(id: String, enabled: Boolean): Result<Unit> =
        runCatching { repository.setEnabled(id, enabled) }
}

class ExecutePluginActionUseCase @Inject constructor(private val repository: PluginRepository) {
    suspend operator fun invoke(pluginId: String, actionId: String, device: Device?): Result<String> =
        repository.execute(pluginId, actionId, device)
}

class ImportSamplePluginUseCase @Inject constructor(private val repository: PluginRepository) {
    suspend operator fun invoke(): Result<PluginRecord> = repository.importSamplePlugin()
}

class ObserveSettingsUseCase @Inject constructor(private val repository: SettingsRepository) {
    operator fun invoke(): StateFlow<AppSettings> = repository.settings
}

class UpdateSettingsUseCase @Inject constructor(private val repository: SettingsRepository) {
    suspend operator fun invoke(transform: (AppSettings) -> AppSettings): Result<Unit> =
        runCatching { repository.update(transform) }
}
