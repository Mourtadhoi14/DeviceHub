package dev.devicehub.domain.discovery

import dev.devicehub.domain.model.Platform

/**
 * One endpoint seen on the LAN, before any trust or identity verification.
 * Discovery never implies authorization.
 */
data class DiscoveredEndpoint(
    val serviceName: String,
    val host: String,
    val port: Int,
    val platformHint: Platform,
    val connectorId: String,
    val sourceId: String,
    val attributes: Map<String, String> = emptyMap(),
    val discoveredAt: Long = System.currentTimeMillis(),
)

/**
 * A local-network discovery channel. Implementations may use mDNS (NsdManager), SSDP, an
 * active subnet sweep or a UDP beacon. Sources only *observe*; they never pair or connect.
 */
interface LanDiscoverySource {
    val id: String
    val displayName: String

    /** mDNS service types this source listens to, if any. */
    val mdnsServiceTypes: List<String> get() = emptyList()

    /** Emits endpoints as they are found. Collection starts discovery, cancellation stops it. */
    fun discover(): kotlinx.coroutines.flow.Flow<DiscoveredEndpoint>
}

enum class DiscoveryStatus {
    IDLE,
    RUNNING,
    STOPPED,
    PERMISSION_REQUIRED,
    FAILED,
}

data class DiscoveryState(
    val status: DiscoveryStatus = DiscoveryStatus.IDLE,
    val sourceCount: Int = 0,
    val lastScanAt: Long? = null,
    val error: String? = null,
)
