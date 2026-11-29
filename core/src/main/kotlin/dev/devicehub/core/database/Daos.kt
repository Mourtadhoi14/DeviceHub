package dev.devicehub.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY isFavorite DESC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices WHERE id = :id")
    fun observeById(id: String): Flow<DeviceEntity?>

    @Query("SELECT * FROM devices WHERE id = :id")
    suspend fun byId(id: String): DeviceEntity?

    @Query("SELECT * FROM devices")
    suspend fun all(): List<DeviceEntity>

    @Upsert
    suspend fun upsert(device: DeviceEntity)

    @Query("UPDATE devices SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean): Int

    @Query("UPDATE devices SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String): Int

    @Query("UPDATE devices SET category = :category WHERE id = :id")
    suspend fun setCategory(id: String, category: String): Int

    @Query("UPDATE devices SET pairingState = :state, capabilities = :capabilities WHERE id = :id")
    suspend fun setPairingState(id: String, state: String, capabilities: String): Int

    @Query(
        "UPDATE devices SET reachability = :reachability, lastLatencyMs = :latencyMs, " +
            "lastSeenAt = :lastSeenAt WHERE id = :id",
    )
    suspend fun updatePresence(id: String, reachability: String, latencyMs: Long?, lastSeenAt: Long): Int

    @Query("DELETE FROM devices WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface DeviceEventDao {
    @Query("SELECT * FROM device_events ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DeviceEventEntity>>

    @Insert
    suspend fun insert(event: DeviceEventEntity)

    @Query("DELETE FROM device_events")
    suspend fun clear()

    @Query("DELETE FROM device_events WHERE timestamp < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)
}

@Dao
interface AutomationDao {
    @Query("SELECT * FROM automations ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AutomationEntity>>

    @Query("SELECT * FROM automations WHERE id = :id")
    suspend fun byId(id: String): AutomationEntity?

    @Query("SELECT * FROM automations")
    suspend fun all(): List<AutomationEntity>

    @Upsert
    suspend fun upsert(automation: AutomationEntity)

    @Query("UPDATE automations SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE automations SET lastFiredAt = :firedAt, fireCount = fireCount + 1 WHERE id = :id")
    suspend fun markFired(id: String, firedAt: Long)

    @Query("DELETE FROM automations WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface PluginDao {
    @Query("SELECT * FROM plugins ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PluginEntity>>

    @Query("SELECT * FROM plugins WHERE id = :id")
    suspend fun byId(id: String): PluginEntity?

    @Query("SELECT * FROM plugins")
    suspend fun all(): List<PluginEntity>

    @Upsert
    suspend fun upsert(plugin: PluginEntity)

    @Query("UPDATE plugins SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM plugins WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ReceivedFileDao {
    @Query("SELECT * FROM received_files ORDER BY receivedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<ReceivedFileEntity>>

    @Insert
    suspend fun insert(file: ReceivedFileEntity)

    @Query("SELECT COUNT(*) FROM received_files")
    suspend fun count(): Int
}
