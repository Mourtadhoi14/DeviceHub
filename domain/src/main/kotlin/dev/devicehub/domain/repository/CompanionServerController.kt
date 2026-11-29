package dev.devicehub.domain.repository

import kotlinx.coroutines.flow.StateFlow

enum class CompanionServerStatus { STOPPED, STARTING, RUNNING, ERROR }

/**
 * State of the DeviceHub companion server that runs on this device. The server exposes the
 * DeviceHub Link protocol so other paired devices can read health and send files.
 */
data class CompanionServerInfo(
    val status: CompanionServerStatus = CompanionServerStatus.STOPPED,
    val port: Int = 8787,
    val localAddress: String? = null,
    /** PIN currently displayed for a pending pairing request, if any. */
    val pendingPairingPin: String? = null,
    val pendingPairingExpiresInSeconds: Int? = null,
    val requestsServed: Int = 0,
    val filesReceived: Int = 0,
    /** Tokens issued to other devices that are still valid (not expired, not revoked). */
    val activePairings: Int = 0,
    val lastError: String? = null,
)

interface CompanionServerController {
    val state: StateFlow<CompanionServerInfo>
    fun start(port: Int)
    fun stop()
    /** Dismisses the pending PIN banner once the user has read it. */
    fun acknowledgePairing()

    /** Re-reads the pairing count from storage (call when the settings screen opens). */
    fun refreshPairings()

    /** Local revocation of every token issued by the companion server. Returns how many were active. */
    fun revokeAllPairings(): Int
}
