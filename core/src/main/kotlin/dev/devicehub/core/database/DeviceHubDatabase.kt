package dev.devicehub.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        DeviceEntity::class,
        DeviceEventEntity::class,
        AutomationEntity::class,
        PluginEntity::class,
        ReceivedFileEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class DeviceHubDatabase : RoomDatabase() {
    abstract fun deviceDao(): DeviceDao
    abstract fun deviceEventDao(): DeviceEventDao
    abstract fun automationDao(): AutomationDao
    abstract fun pluginDao(): PluginDao
    abstract fun receivedFileDao(): ReceivedFileDao

    companion object {
        const val NAME = "devicehub.db"
    }
}
