package dev.devicehub.domain.usecase

import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.repository.DeviceRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveDevicesUseCase @Inject constructor(private val repository: DeviceRepository) {
    operator fun invoke(): Flow<List<Device>> = repository.observeDevices()
}

class ObserveDeviceUseCase @Inject constructor(private val repository: DeviceRepository) {
    operator fun invoke(deviceId: String): Flow<Device?> = repository.observeDevice(deviceId)
}

class ObserveHistoryUseCase @Inject constructor(private val repository: DeviceRepository) {
    operator fun invoke(limit: Int = 60): Flow<List<DeviceEvent>> = repository.observeHistory(limit)
}

class ToggleFavoriteUseCase @Inject constructor(private val repository: DeviceRepository) {
    /** @return the new favorite state. */
    suspend operator fun invoke(device: Device): Result<Boolean> = runCatching {
        val updated = repository.setFavorite(device.id, !device.isFavorite)
            ?: error("Appareil introuvable")
        repository.recordEvent(
            DeviceEvent(
                deviceId = updated.id,
                deviceName = updated.name,
                type = if (updated.isFavorite) DeviceEventType.FAVORITED else DeviceEventType.UNFAVORITED,
            ),
        )
        updated.isFavorite
    }
}

class RenameDeviceUseCase @Inject constructor(private val repository: DeviceRepository) {
    suspend operator fun invoke(deviceId: String, name: String): Result<Unit> = runCatching {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Le nom ne peut pas être vide." }
        require(trimmed.length <= 60) { "Le nom est limité à 60 caractères." }
        val previous = repository.getDevice(deviceId)
        repository.rename(deviceId, trimmed)
        repository.recordEvent(
            DeviceEvent(
                deviceId = deviceId,
                deviceName = trimmed,
                type = DeviceEventType.RENAMED,
                detail = previous?.name?.let { "« $it » → « $trimmed »" },
            ),
        )
    }
}

class SetDeviceCategoryUseCase @Inject constructor(private val repository: DeviceRepository) {
    suspend operator fun invoke(deviceId: String, category: DeviceCategory): Result<Unit> = runCatching {
        val device = repository.setCategory(deviceId, category) ?: error("Appareil introuvable")
        repository.recordEvent(
            DeviceEvent(
                deviceId = device.id,
                deviceName = device.name,
                type = DeviceEventType.CATEGORY_CHANGED,
                detail = category.name,
            ),
        )
    }
}

class DeleteDeviceUseCase @Inject constructor(
    private val deviceRepository: DeviceRepository,
    private val pairingRepository: dev.devicehub.domain.repository.PairingRepository,
) {
    suspend operator fun invoke(deviceId: String): Result<Unit> = runCatching {
        pairingRepository.unpair(deviceId)
        val device = deviceRepository.getDevice(deviceId)
        deviceRepository.delete(deviceId)
        deviceRepository.recordEvent(
            DeviceEvent(
                deviceId = null,
                deviceName = device?.name ?: "Appareil",
                type = DeviceEventType.DELETED,
            ),
        )
    }
}

class ClearHistoryUseCase @Inject constructor(private val repository: DeviceRepository) {
    suspend operator fun invoke(): Result<Unit> = runCatching { repository.clearHistory() }
}

private typealias DeviceEventType = dev.devicehub.domain.model.DeviceEventType
