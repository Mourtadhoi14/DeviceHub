package dev.devicehub.companion.server

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.devicehub.domain.repository.CompanionServerController
import dev.devicehub.domain.repository.CompanionServerInfo
import dev.devicehub.domain.repository.CompanionServerStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow

@Singleton
class CompanionServerControllerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val stateHolder: CompanionServerStateHolder,
) : CompanionServerController {

    override val state: StateFlow<CompanionServerInfo> = stateHolder.state

    override fun start(port: Int) {
        stateHolder.update {
            it.copy(status = CompanionServerStatus.STARTING, port = port.coerceIn(1024, 65535))
        }
        val intent = Intent(context, CompanionService::class.java)
            .putExtra(CompanionService.EXTRA_PORT, port.coerceIn(1024, 65535))
        runCatching { ContextCompat.startForegroundService(context, intent) }
            .onFailure { failure ->
                stateHolder.update {
                    it.copy(
                        status = CompanionServerStatus.ERROR,
                        lastError = "Démarrage refusé : ${failure.message}",
                    )
                }
            }
    }

    override fun stop() {
        runCatching { context.stopService(Intent(context, CompanionService::class.java)) }
        stateHolder.update {
            it.copy(
                status = CompanionServerStatus.STOPPED,
                pendingPairingPin = null,
                pendingPairingExpiresInSeconds = null,
            )
        }
    }

    override fun acknowledgePairing() {
        stateHolder.update { it.copy(pendingPairingPin = null, pendingPairingExpiresInSeconds = null) }
    }

    override fun refreshPairings() {
        val active = runCatching {
            AndroidAgentStorage(context).tokens(System.currentTimeMillis()).size
        }.getOrDefault(stateHolder.state.value.activePairings)
        stateHolder.update { it.copy(activePairings = active) }
    }

    override fun revokeAllPairings(): Int {
        val revoked = runCatching {
            AndroidAgentStorage(context).revokeAll()
        }.getOrDefault(0)
        stateHolder.update { it.copy(activePairings = 0) }
        return revoked
    }
}
