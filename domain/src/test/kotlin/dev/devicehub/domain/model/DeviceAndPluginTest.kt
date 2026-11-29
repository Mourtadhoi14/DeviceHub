package dev.devicehub.domain.model

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test

class DeviceAndPluginTest {

    private fun device(pairingState: PairingState) = Device(
        id = "linux:workstation",
        name = "Workstation",
        host = "192.168.1.10",
        port = 8787,
        platform = Platform.LINUX,
        connectorId = "devicehub-link",
        pairingState = pairingState,
        capabilities = setOf(DeviceCapability.REMOTE_CONTROL, DeviceCapability.FILE_TRANSFER),
    )

    @Test
    fun `discovered devices are never controllable before pairing`() {
        val unpaired = device(PairingState.UNPAIRED)
        assertTrue(unpaired.effectiveCapabilities.isEmpty())
        assertFalse(unpaired.can(DeviceCapability.REMOTE_CONTROL))
    }

    @Test
    fun `paired devices expose only advertised capabilities`() {
        val paired = device(PairingState.PAIRED)
        assertTrue(paired.can(DeviceCapability.REMOTE_CONTROL))
        assertFalse(paired.can(DeviceCapability.HEALTH_CHECK))
    }

    @Test
    fun `platform parsing accepts agent aliases`() {
        assertEquals(Platform.WINDOWS, Platform.fromWire("win64"))
        assertEquals(Platform.LINUX, Platform.fromWire("darwin"))
        assertEquals(Platform.ANDROID_TV, Platform.fromWire("googletv"))
        assertEquals(Platform.PLAYSTATION, Platform.fromWire("ps4"))
        assertEquals(Platform.UNKNOWN, Platform.fromWire(null))
    }

    @Test
    fun `valid plugin manifest decodes`() {
        val raw = """
            {
              "id": "example.webhook",
              "name": "Exemple",
              "version": "1.0.0",
              "actions": [
                { "id": "notify", "label": "Notifier", "type": "webhook", "url_template": "http://192.168.1.5/hook" }
              ]
            }
        """.trimIndent()
        val manifest = PluginManifestCodec.decode(raw).getOrThrow()
        assertEquals("example.webhook", manifest.id)
        assertTrue(PluginManifestValidator.validate(manifest).isEmpty())
        assertEquals(PluginActionType.WEBHOOK, manifest.actions.single().actionType)
    }

    @Test
    fun `invalid plugin manifests are rejected with actionable errors`() {
        val badId = PluginManifest(id = "BAD ID", name = "", version = "", actions = emptyList())
        val errors = PluginManifestValidator.validate(badId)
        assertTrue(errors.size >= 3)

        val unsafeAction = PluginManifest(
            id = "example.safe",
            name = "Safe",
            version = "1.0.0",
            actions = listOf(
                PluginAction(
                    id = "open",
                    label = "Open",
                    type = "shell",
                    urlTemplate = "javascript:alert(1)",
                ),
            ),
        )
        val actionErrors = PluginManifestValidator.validate(unsafeAction)
        assertTrue(actionErrors.any { it.contains("type inconnu") })
        assertTrue(actionErrors.any { it.contains("http") })
    }

    @Test
    fun `plugin device matching filters by platform and category`() {
        val record = PluginRecord(
            manifest = PluginManifest(
                id = "example.android",
                name = "Android only",
                version = "1",
                deviceMatch = PluginDeviceMatch(platforms = listOf("ANDROID"), categories = listOf("PHONE")),
            ),
            source = "test",
        )
        val android = Device(
            id = "a",
            name = "Phone",
            host = "10.0.0.2",
            port = 8787,
            platform = Platform.ANDROID,
            connectorId = "devicehub-link",
            category = DeviceCategory.PHONE,
        )
        val linux = android.copy(id = "b", platform = Platform.LINUX, category = DeviceCategory.COMPUTER)
        assertTrue(record.matches(android))
        assertFalse(record.matches(linux))
    }

    @Test
    fun `automation drafts validate required fields`() {
        val invalid = AutomationDraft(
            name = " ",
            trigger = AutomationTrigger(AutomationTriggerType.DEVICE_ONLINE),
            action = AutomationAction(AutomationActionType.WEBHOOK, webhookUrl = "ftp://nope"),
        )
        val errors = invalid.validate()
        assertEquals(2, errors.size)
        assertNotNull(errors.firstOrNull { it.contains("nom") })
    }
}
