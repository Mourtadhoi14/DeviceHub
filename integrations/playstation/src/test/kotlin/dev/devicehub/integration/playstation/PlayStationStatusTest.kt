package dev.devicehub.integration.playstation

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class PlayStationStatusTest {

    @Test
    fun `parses the console status document`() {
        val raw = """
            <status code="200" reason="OK">
                <host-id>AA:BB:CC:DD:EE:FF</host-id>
                <host-type>PS4</host-type>
                <host-name>Salon</host-name>
                <host-request-port>997</host-request-port>
                <version>8.00</version>
            </status>
        """.trimIndent()
        val status = PlayStationConnector.parseStatus(raw)
        assertEquals("AA:BB:CC:DD:EE:FF", status.hostId)
        assertEquals("Salon", status.hostName)
        assertEquals("PS4", status.hostType)
        assertEquals(997, status.hostRequestPort)
        assertEquals("8.00", status.version)
        assertTrue(status.isOk)
    }

    @Test
    fun `missing fields do not crash parsing`() {
        val status = PlayStationConnector.parseStatus("<status code=\"503\"></status>")
        assertEquals("", status.hostName)
        assertEquals(0, status.hostRequestPort)
        assertEquals(503, status.statusCode)
        assertTrue(!status.isOk)
    }
}
