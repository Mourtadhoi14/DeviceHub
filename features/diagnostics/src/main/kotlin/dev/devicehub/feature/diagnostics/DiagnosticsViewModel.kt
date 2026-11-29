package dev.devicehub.feature.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.devicehub.domain.model.DiagnosticsReport
import dev.devicehub.domain.model.NetworkSnapshot
import dev.devicehub.domain.model.SubnetProbe
import dev.devicehub.domain.usecase.GetNetworkSnapshotUseCase
import dev.devicehub.domain.usecase.ObserveDevicesUseCase
import dev.devicehub.domain.usecase.RunFullDiagnosticsUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DiagnosticsUiState(
    val snapshot: NetworkSnapshot? = null,
    val devices: List<dev.devicehub.domain.model.Device> = emptyList(),
    val probes: List<SubnetProbe> = emptyList(),
    val report: DiagnosticsReport? = null,
    val running: Boolean = false,
    val scannedHosts: Int = 0,
    val error: String? = null,
)

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    observeDevices: ObserveDevicesUseCase,
    private val getNetworkSnapshot: GetNetworkSnapshotUseCase,
    private val runFullDiagnostics: RunFullDiagnosticsUseCase,
) : ViewModel() {

    private val local = MutableStateFlow(LocalState())

    val state: StateFlow<DiagnosticsUiState> = combine(
        observeDevices(),
        local,
    ) { devices, localState ->
        DiagnosticsUiState(
            snapshot = localState.snapshot,
            devices = devices,
            probes = localState.probes,
            report = localState.report,
            running = localState.running,
            scannedHosts = localState.probes.size,
            error = localState.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiagnosticsUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            local.value = local.value.copy(error = null)
            runCatching { getNetworkSnapshot() }
                .onSuccess { local.value = local.value.copy(snapshot = it) }
                .onFailure { local.value = local.value.copy(error = it.message) }
        }
    }

    fun runDiagnostics() {
        if (local.value.running) return
        viewModelScope.launch {
            local.value = local.value.copy(running = true, probes = emptyList(), error = null)
            runCatching {
                runFullDiagnostics { probe ->
                    local.value = local.value.copy(probes = local.value.probes + probe)
                }
            }
                .onSuccess { report ->
                    local.value = local.value.copy(
                        running = false,
                        report = report,
                        snapshot = report.snapshot,
                        probes = report.probes,
                    )
                }
                .onFailure {
                    local.value = local.value.copy(running = false, error = it.message ?: "Diagnostic impossible.")
                }
        }
    }

    private data class LocalState(
        val snapshot: NetworkSnapshot? = null,
        val probes: List<SubnetProbe> = emptyList(),
        val report: DiagnosticsReport? = null,
        val running: Boolean = false,
        val error: String? = null,
    )
}
