package dev.devicehub.data.repository

import dev.devicehub.core.di.ApplicationScope
import dev.devicehub.core.prefs.SettingsDataStore
import dev.devicehub.domain.model.AppSettings
import dev.devicehub.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStore: SettingsDataStore,
    @ApplicationScope scope: CoroutineScope,
) : SettingsRepository {

    override val settings: StateFlow<AppSettings> = dataStore.settings.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings(),
    )

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.update(transform)
    }
}
