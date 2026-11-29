package dev.devicehub.companion.agent

import dev.devicehub.link.LinkContract
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UdpBeaconBroadcasterTest {

    @Test
    fun `beacon payload matches the listener contract`() {
        val payload = UdpBeaconBroadcaster.BeaconPayload(
            magic = LinkContract.BEACON_MAGIC,
            id = "device-1",
            name = "Pixel",
            platform = "android",
            port = 8787,
            capabilities = listOf("files", "health"),
        )
        val json = UdpBeaconBroadcaster.BeaconPayload.json
            .encodeToString(UdpBeaconBroadcaster.BeaconPayload.serializer(), payload)

        assertTrue(json.contains("\"magic\":\"DEVICEHUB1\""))
        assertTrue(json.contains("\"port\":8787"))

        val decoded = UdpBeaconBroadcaster.BeaconPayload.json
            .decodeFromString(UdpBeaconBroadcaster.BeaconPayload.serializer(), json)
        assertEquals("DEVICEHUB1", decoded.magic)
        assertEquals(listOf("files", "health"), decoded.capabilities)
    }

    @Test
    fun `broadcast targets are discoverable and stop is idempotent`() {
        val broadcaster = UdpBeaconBroadcaster(
            id = "device-1",
            name = "Pixel",
            capabilities = listOf("health"),
            intervalMs = 60_000,
        )
        assertTrue(broadcaster.broadcastTargets().isNotEmpty())
        broadcaster.stop()
        broadcaster.stop()
        assertFalse(broadcaster.broadcastTargets().isEmpty())
    }
}
