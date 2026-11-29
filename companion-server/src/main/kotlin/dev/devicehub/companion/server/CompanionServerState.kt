package dev.devicehub.companion.server

import dev.devicehub.domain.repository.CompanionServerInfo
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Single source of truth shared by the foreground service and the UI. */
@Singleton
class CompanionServerStateHolder @Inject constructor() {
    private val _state = MutableStateFlow(CompanionServerInfo())
    val state: StateFlow<CompanionServerInfo> = _state.asStateFlow()

    fun update(transform: (CompanionServerInfo) -> CompanionServerInfo) {
        _state.update(transform)
    }
}
