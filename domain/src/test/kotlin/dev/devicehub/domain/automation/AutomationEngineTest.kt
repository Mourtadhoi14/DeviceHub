package dev.devicehub.domain.automation

import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationAction
import dev.devicehub.domain.model.AutomationActionType
import dev.devicehub.domain.model.AutomationEvent
import dev.devicehub.domain.model.AutomationTrigger
import dev.devicehub.domain.model.AutomationTriggerType
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.Platform
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class AutomationEngineTest {

    private val engine = AutomationEngine()

    private fun device(id: String = "d1") = Device(
        id = id,
        name = "Bureau",
        host = "192.168.1.20",
        port = 8787,
        platform = Platform.LINUX,
        connectorId = "devicehub-link",
    )

    private fun automation(
        id: String = "a1",
        enabled: Boolean = true,
        triggerDeviceId: String? = null,
        actionDeviceId: String? = null,
        actionType: AutomationActionType = AutomationActionType.NOTIFY,
    ) = Automation(
        id = id,
        name = "Rule $id",
        enabled = enabled,
        trigger = AutomationTrigger(AutomationTriggerType.DEVICE_ONLINE, triggerDeviceId),
        action = AutomationAction(actionType, actionDeviceId, message = "hi"),
    )

    @Test
    fun `disabled rules never match`() {
        val result = engine.match(
            listOf(automation(enabled = false)),
            AutomationEvent(AutomationTriggerType.DEVICE_ONLINE, device()),
            listOf(device()),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `trigger types must match the event`() {
        val result = engine.match(
            listOf(automation()),
            AutomationEvent(AutomationTriggerType.DEVICE_OFFLINE, device()),
            listOf(device()),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `a device-bound rule only fires for that device`() {
        val result = engine.match(
            listOf(automation(triggerDeviceId = "d2")),
            AutomationEvent(AutomationTriggerType.DEVICE_ONLINE, device("d1")),
            listOf(device("d1"), device("d2")),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `action without target uses the event device`() {
        val target = device("d1")
        val result = engine.match(
            listOf(automation()),
            AutomationEvent(AutomationTriggerType.DEVICE_ONLINE, target),
            listOf(target),
        )
        assertEquals(1, result.size)
        assertEquals(target, result.single().targetDevice)
    }

    @Test
    fun `action target overrides the trigger device`() {
        val eventDevice = device("d1")
        val actionDevice = device("d2")
        val result = engine.match(
            listOf(automation(actionDeviceId = "d2")),
            AutomationEvent(AutomationTriggerType.DEVICE_ONLINE, eventDevice),
            listOf(eventDevice, actionDevice),
        )
        assertEquals(actionDevice, result.single().targetDevice)
    }

    @Test
    fun `new device events require a device payload`() {
        val rules = listOf(
            automation().copy(trigger = AutomationTrigger(AutomationTriggerType.NEW_DEVICE_DISCOVERED)),
        )
        assertTrue(
            engine.match(rules, AutomationEvent(AutomationTriggerType.NEW_DEVICE_DISCOVERED, null), emptyList())
                .isEmpty(),
        )
        assertEquals(
            1,
            engine.match(
                rules,
                AutomationEvent(AutomationTriggerType.NEW_DEVICE_DISCOVERED, device()),
                listOf(device()),
            ).size,
        )
    }
}
