package dev.devicehub

import android.app.Application
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import dev.devicehub.core.di.ApplicationScope
import dev.devicehub.domain.repository.AutomationRepository
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DiscoveryRepository
import dev.devicehub.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@HiltAndroidApp
class DeviceHubApplication : Application() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var discoveryRepository: DiscoveryRepository

    @Inject
    lateinit var automationRepository: AutomationRepository

    @Inject
    lateinit var deviceRepository: DeviceRepository

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        startDiscoveryController()
        startAutomationHeartbeat()
        pruneHistoryAtStartup()
    }

    private fun startDiscoveryController() {
        applicationScope.launch {
            settingsRepository.settings
                .map { it.discoveryEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    runCatching {
                        if (enabled) discoveryRepository.startListening() else discoveryRepository.stopListening()
                    }.onFailure { Log.w(TAG, "Discovery toggle failed: ${it.message}") }
                }
        }
    }

    private fun startAutomationHeartbeat() {
        applicationScope.launch {
            while (isActive) {
                delay(HEARTBEAT_MS)
                if (settingsRepository.settings.value.autoConnectToPairedDevices) {
                    runCatching { automationRepository.sweepDeviceStates() }
                        .onFailure { Log.w(TAG, "Automation sweep failed: ${it.message}") }
                }
            }
        }
    }

    private fun pruneHistoryAtStartup() {
        applicationScope.launch {
            runCatching {
                deviceRepository.pruneHistory(settingsRepository.settings.value.retainHistoryDays)
            }
        }
    }

    private companion object {
        const val TAG = "DeviceHubApp"
        const val HEARTBEAT_MS = 120_000L
    }
}
