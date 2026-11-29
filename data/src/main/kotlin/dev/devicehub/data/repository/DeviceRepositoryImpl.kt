package dev.devicehub.data.repository

import dev.devicehub.core.database.DeviceDao
import dev.devicehub.core.database.DeviceEventDao
import dev.devicehub.core.di.IoDispatcher
import dev.devicehub.data.mapper.EntityMappers.toDomain
import dev.devicehub.data.mapper.EntityMappers.toEntity
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.PairingState
import dev.devicehub.domain.repository.DeviceRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class DeviceRepositoryImpl @Inject constructor(
    private val deviceDao: DeviceDao,
    private val eventDao: DeviceEventDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) : DeviceRepository {

    override fun observeDevices(): Flow<List<Device>> =
        deviceDao.observeAll().map { entities -> entities.map { it.toDomain() } }.flowOn(io)

    override fun observeDevice(id: String): Flow<Device?> =
        deviceDao.observeById(id).map { it?.toDomain() }.flowOn(io)

    override fun observeHistory(limit: Int): Flow<List<DeviceEvent>> =
        eventDao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }.flowOn(io)

    override suspend fun getDevice(id: String): Device? = withContext(io) {
        deviceDao.byId(id)?.toDomain()
    }

    override suspend fun saveDevice(device: Device) = withContext(io) {
        deviceDao.upsert(device.toEntity())
    }

    override suspend fun setFavorite(id: String, favorite: Boolean): Device? = withContext(io) {
        deviceDao.setFavorite(id, favorite)
        deviceDao.byId(id)?.toDomain()
    }

    override suspend fun rename(id: String, name: String): Device? = withContext(io) {
        deviceDao.rename(id, name)
        deviceDao.byId(id)?.toDomain()
    }

    override suspend fun setCategory(id: String, category: DeviceCategory): Device? = withContext(io) {
        deviceDao.setCategory(id, category.name)
        deviceDao.byId(id)?.toDomain()
    }

    override suspend fun setPairing(
        deviceId: String,
        state: PairingState,
        capabilities: Set<DeviceCapability>,
    ): Unit = withContext(io) {
        deviceDao.setPairingState(
            id = deviceId,
            state = state.name,
            capabilities = capabilities.joinToString(",") { it.name },
        )
    }

    override suspend fun updateReachability(deviceId: String, online: Boolean, latencyMs: Long?) =
        withContext(io) {
            val existing = deviceDao.byId(deviceId) ?: return@withContext
            deviceDao.updatePresence(
                id = deviceId,
                reachability = if (online) {
                    dev.devicehub.domain.model.Reachability.ONLINE.name
                } else {
                    dev.devicehub.domain.model.Reachability.OFFLINE.name
                },
                latencyMs = latencyMs,
                lastSeenAt = if (online) System.currentTimeMillis() else existing.lastSeenAt,
            )
        }

    override suspend fun delete(id: String) = withContext(io) {
        deviceDao.delete(id)
    }

    override suspend fun recordEvent(event: DeviceEvent) = withContext(io) {
        eventDao.insert(event.toEntity())
    }

    override suspend fun clearHistory() = withContext(io) {
        eventDao.clear()
    }

    override suspend fun pruneHistory(olderThanDays: Int) = withContext(io) {
        val cutoff = System.currentTimeMillis() - olderThanDays.coerceAtLeast(1) * 86_400_000L
        eventDao.deleteOlderThan(cutoff)
    }
}
