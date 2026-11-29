package dev.devicehub.domain.repository

import dev.devicehub.domain.discovery.DiscoveredEndpoint
import dev.devicehub.domain.discovery.DiscoveryState
import dev.devicehub.domain.model.AppSettings
import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationDraft
import dev.devicehub.domain.model.AutomationExecution
import dev.devicehub.domain.model.ConnectorProbe
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.DeviceHealth
import dev.devicehub.domain.model.DiagnosticsReport
import dev.devicehub.domain.model.PairingChallenge
import dev.devicehub.domain.model.PluginManifest
import dev.devicehub.domain.model.PluginRecord
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.model.ReceivedFile
import dev.devicehub.domain.model.SubnetProbe
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DeviceRepository {
    fun observeDevices(): Flow<List<Device>>
    fun observeDevice(id: String): Flow<Device?>
    fun observeHistory(limit: Int = 100): Flow<List<DeviceEvent>>

    suspend fun getDevice(id: String): Device?
    suspend fun saveDevice(device: Device)
    suspend fun setFavorite(id: String, favorite: Boolean): Device?
    suspend fun rename(id: String, name: String): Device?
    suspend fun setCategory(id: String, category: DeviceCategory): Device?
    suspend fun setPairing(deviceId: String, state: dev.devicehub.domain.model.PairingState, capabilities: Set<dev.devicehub.domain.model.DeviceCapability>)
    suspend fun updateReachability(deviceId: String, online: Boolean, latencyMs: Long?)
    suspend fun delete(id: String)
    suspend fun recordEvent(event: DeviceEvent)
    suspend fun clearHistory()
    suspend fun pruneHistory(olderThanDays: Int)
}

interface DiscoveryRepository {
    val state: StateFlow<DiscoveryState>
    fun observeDiscovered(): Flow<List<DiscoveredEndpoint>>

    /** Starts a listening session (mDNS/SSDP/UDP) until [stop] is called. */
    suspend fun startListening()
    suspend fun stopListening()

    /** One active scan: passive sources + subnet/agent probe, results persisted as devices. */
    suspend fun scanNow(): List<Device>
    suspend fun probeHost(host: String, port: Int): Result<ConnectorProbe>
}

interface PairingRepository {
    suspend fun requestPairing(deviceId: String): Result<PairingChallenge>
    suspend fun confirmPairing(deviceId: String, pairingId: String, pin: String): Result<Device>
    suspend fun unpair(deviceId: String)
    suspend fun hasToken(deviceId: String): Boolean
}

interface RemoteRepository {
    suspend fun sendKey(deviceId: String, key: RemoteKey): Result<Unit>
}

interface TransferRepository {
    fun upload(deviceId: String, payload: TransferPayload): Flow<TransferState>
    fun observeReceivedFiles(): Flow<List<ReceivedFile>>
    /** Server-side storage directory that the companion server writes into. */
    fun storageDirectory(): String
}

interface DiagnosticsRepository {
    suspend fun networkSnapshot(): dev.devicehub.domain.model.NetworkSnapshot
    suspend fun scanSubnet(onProbe: (SubnetProbe) -> Unit): List<SubnetProbe>
    suspend fun healthOf(device: Device): DeviceHealth
    suspend fun runFullDiagnostics(onProbe: (SubnetProbe) -> Unit = {}): DiagnosticsReport
}

interface AutomationRepository {
    fun observeAutomations(): Flow<List<Automation>>
    suspend fun getAutomation(id: String): Automation?
    suspend fun create(draft: AutomationDraft): Result<Automation>
    suspend fun setEnabled(id: String, enabled: Boolean)
    suspend fun update(automation: Automation)
    suspend fun delete(id: String)
    suspend fun runNow(automation: Automation): Result<Unit>
    /** Evaluates every enabled rule against [event] and executes matches. */
    suspend fun dispatch(event: dev.devicehub.domain.model.AutomationEvent): List<AutomationExecution>
    suspend fun sweepDeviceStates()
}

interface PluginRepository {
    fun observePlugins(): Flow<List<PluginRecord>>
    suspend fun refresh()
    suspend fun installFromJson(raw: String): Result<PluginRecord>
    suspend fun setEnabled(id: String, enabled: Boolean)
    suspend fun remove(id: String)
    /** Executes a manifest action; returns a human-readable outcome. */
    suspend fun execute(pluginId: String, actionId: String, device: Device?): Result<String>
    suspend fun importSamplePlugin(): Result<PluginRecord>
    fun pluginDirectory(): String
}

interface SettingsRepository {
    val settings: StateFlow<AppSettings>
    suspend fun update(transform: (AppSettings) -> AppSettings)
}

/**
 * Local trusted-token storage; implementations must never expose tokens to the UI.
 *
 * Tokens carry an expiry ([expiresAt]) so a token the receiver would refuse is never presented:
 * [tokenFor] returns `null` once the token is close to its hard expiry, and the device must be
 * paired again.
 */
interface DeviceTokenStore {
    suspend fun putToken(deviceId: String, token: String, expiresAt: Long)
    suspend fun tokenFor(deviceId: String): String?

    /** Hard expiry stored with the token, `null` when nothing is stored. */
    suspend fun expiresAt(deviceId: String): Long?

    suspend fun remove(deviceId: String)
    suspend fun clear()
}
