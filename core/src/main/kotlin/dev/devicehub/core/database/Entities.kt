package dev.devicehub.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val platform: String,
    val connectorId: String,
    val category: String,
    val isFavorite: Boolean,
    val pairingState: String,
    /** Comma-separated capability names; kept as text so migrations stay trivial. */
    val capabilities: String,
    val reachability: String,
    val lastSeenAt: Long,
    val lastLatencyMs: Long?,
    val model: String?,
    val firmware: String?,
)

@Entity(tableName = "device_events", indices = [Index("timestamp"), Index("deviceId")])
data class DeviceEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceId: String?,
    val deviceName: String,
    val type: String,
    val detail: String?,
    val timestamp: Long,
)

@Entity(tableName = "automations")
data class AutomationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val enabled: Boolean,
    val triggerType: String,
    val triggerDeviceId: String?,
    val actionType: String,
    val actionDeviceId: String?,
    val webhookUrl: String?,
    val message: String?,
    val lastFiredAt: Long?,
    val fireCount: Int,
    val createdAt: Long,
)

@Entity(tableName = "plugins")
data class PluginEntity(
    @PrimaryKey val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val manifestJson: String,
    val source: String,
    val enabled: Boolean,
    val installedAt: Long,
    val error: String?,
)

@Entity(tableName = "received_files")
data class ReceivedFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val sizeBytes: Long,
    val receivedAt: Long,
    val senderId: String?,
)
