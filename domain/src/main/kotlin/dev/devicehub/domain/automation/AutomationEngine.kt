package dev.devicehub.domain.automation

import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationEvent
import dev.devicehub.domain.model.AutomationExecution
import dev.devicehub.domain.model.AutomationTriggerType
import dev.devicehub.domain.model.Device

/**
 * Pure rule matcher. Kept free of I/O so it can be unit-tested exhaustively.
 *
 * Matching rules:
 *  - A disabled automation never fires.
 *  - The trigger type must match the event type.
 *  - A trigger bound to a device only fires for that device; null = any device.
 *  - The target device of the action is the automation's device, or the event device.
 */
class AutomationEngine {
    fun match(
        automations: List<Automation>,
        event: AutomationEvent,
        devices: List<Device>,
    ): List<AutomationExecution> {
        if (event.type == AutomationTriggerType.NEW_DEVICE_DISCOVERED && event.device == null) return emptyList()
        return automations
            .filter { it.enabled }
            .filter { it.trigger.type == event.type }
            .filter { automation ->
                val bound = automation.trigger.deviceId
                bound == null || bound == event.device?.id
            }
            .map { automation ->
                val targetId = automation.action.deviceId ?: event.device?.id
                AutomationExecution(
                    automation = automation,
                    action = automation.action,
                    targetDevice = devices.firstOrNull { it.id == targetId } ?: event.device,
                    event = event,
                )
            }
    }
}
