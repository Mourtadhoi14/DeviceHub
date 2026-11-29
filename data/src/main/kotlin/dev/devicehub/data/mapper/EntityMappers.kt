package dev.devicehub.data.mapper

import dev.devicehub.core.database.AutomationEntity
import dev.devicehub.core.database.DeviceEntity
import dev.devicehub.core.database.DeviceEventEntity
import dev.devicehub.core.database.PluginEntity
import dev.devicehub.core.database.ReceivedFileEntity
import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationAction
import dev.devicehub.domain.model.AutomationActionType
import dev.devicehub.domain.model.AutomationTrigger
import dev.devicehub.domain.model.AutomationTriggerType
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCapability
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.DeviceEventType
import dev.devicehub.domain.model.PairingState
import dev.devicehub.domain.model.Platform
import dev.devicehub.domain.model.PluginManifest
import dev.devicehub.domain.model.PluginRecord
import dev.devicehub.domain.model.Reachability
import dev.devicehub.domain.model.ReceivedFile

object EntityMappers {

    fun DeviceEntity.toDomain(): Device = Device(
        id = id,
        name = name,
        host = host,
        port = port,
        platform = enumValueOrDefault(platform, Platform.UNKNOWN),
        connectorId = connectorId,
        category = enumValueOrDefault(category, DeviceCategory.OTHER),
        isFavorite = isFavorite,
        pairingState = enumValueOrDefault(pairingState, PairingState.UNPAIRED),
        capabilities = capabilities
            .split(',')
            .mapNotNull { runCatching { DeviceCapability.valueOf(it.trim()) }.getOrNull() }
            .toSet(),
        reachability = enumValueOrDefault(reachability, Reachability.UNKNOWN),
        lastSeenAt = lastSeenAt,
        lastLatencyMs = lastLatencyMs,
        model = model,
        firmware = firmware,
    )

    fun Device.toEntity(): DeviceEntity = DeviceEntity(
        id = id,
        name = name,
        host = host,
        port = port,
        platform = platform.name,
        connectorId = connectorId,
        category = category.name,
        isFavorite = isFavorite,
        pairingState = pairingState.name,
        capabilities = capabilities.joinToString(",") { it.name },
        reachability = reachability.name,
        lastSeenAt = lastSeenAt,
        lastLatencyMs = lastLatencyMs,
        model = model,
        firmware = firmware,
    )

    fun DeviceEventEntity.toDomain(): DeviceEvent = DeviceEvent(
        id = id,
        deviceId = deviceId,
        deviceName = deviceName,
        type = enumValueOrDefault(type, DeviceEventType.DISCOVERED),
        detail = detail,
        timestamp = timestamp,
    )

    fun DeviceEvent.toEntity(): DeviceEventEntity = DeviceEventEntity(
        id = id,
        deviceId = deviceId,
        deviceName = deviceName,
        type = type.name,
        detail = detail,
        timestamp = timestamp,
    )

    fun AutomationEntity.toDomain(): Automation = Automation(
        id = id,
        name = name,
        enabled = enabled,
        trigger = AutomationTrigger(
            type = enumValueOrDefault(triggerType, AutomationTriggerType.DEVICE_ONLINE),
            deviceId = triggerDeviceId,
        ),
        action = AutomationAction(
            type = enumValueOrDefault(actionType, AutomationActionType.NOTIFY),
            deviceId = actionDeviceId,
            webhookUrl = webhookUrl,
            message = message,
        ),
        lastFiredAt = lastFiredAt,
        fireCount = fireCount,
        createdAt = createdAt,
    )

    fun Automation.toEntity(): AutomationEntity = AutomationEntity(
        id = id,
        name = name,
        enabled = enabled,
        triggerType = trigger.type.name,
        triggerDeviceId = trigger.deviceId,
        actionType = action.type.name,
        actionDeviceId = action.deviceId,
        webhookUrl = action.webhookUrl,
        message = action.message,
        lastFiredAt = lastFiredAt,
        fireCount = fireCount,
        createdAt = createdAt,
    )

    fun PluginEntity.toDomain(): PluginRecord = PluginRecord(
        manifest = runCatching {
            dev.devicehub.domain.model.PluginManifestCodec.decode(manifestJson).getOrThrow()
        }.getOrElse {
            PluginManifest(
                id = id,
                name = name,
                version = version,
                author = author,
                description = description,
            )
        },
        source = source,
        enabled = enabled,
        error = error,
    )

    fun ReceivedFileEntity.toDomain(): ReceivedFile = ReceivedFile(
        fileName = fileName,
        sizeBytes = sizeBytes,
        receivedAt = receivedAt,
        senderId = senderId,
    )

    private inline fun <reified T : Enum<T>> enumValueOrDefault(value: String, fallback: T): T =
        runCatching { enumValueOf<T>(value) }.getOrDefault(fallback)
}
