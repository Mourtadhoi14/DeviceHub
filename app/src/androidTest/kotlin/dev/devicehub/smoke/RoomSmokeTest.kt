package dev.devicehub.smoke

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.devicehub.core.database.DeviceEntity
import dev.devicehub.core.database.DeviceEventEntity
import dev.devicehub.core.database.DeviceHubDatabase
import dev.devicehub.core.database.ReceivedFileEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke test: the real Room database builds on the device and every DAO used by the app's main
 * flows reads back what it writes. Does not test migrations or on-disk persistence.
 */
@RunWith(AndroidJUnit4::class)
class RoomSmokeTest {

    private lateinit var database: DeviceHubDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            DeviceHubDatabase::class.java,
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun devicesEventsAndReceivedFilesRoundTrip() = runBlocking {
        val deviceDao = database.deviceDao()
        deviceDao.upsert(
            DeviceEntity(
                id = "dev-1",
                name = "Studio PC",
                host = "192.168.1.20",
                port = 8787,
                platform = "linux",
                connectorId = "devicehub-link",
                category = "COMPUTER",
                isFavorite = false,
                pairingState = "UNPAIRED",
                capabilities = "files,health",
                reachability = "UNKNOWN",
                lastSeenAt = 0,
                lastLatencyMs = null,
                model = null,
                firmware = null,
            ),
        )

        val stored = deviceDao.byId("dev-1")
        assertNotNull(stored)
        assertEquals("Studio PC", stored?.name)
        assertEquals(1, deviceDao.observeAll().first().size)

        deviceDao.setPairingState("dev-1", "PAIRED", "files")
        assertEquals("PAIRED", deviceDao.byId("dev-1")?.pairingState)

        database.deviceEventDao().insert(
            DeviceEventEntity(
                deviceId = "dev-1",
                deviceName = "Studio PC",
                type = "PAIRED",
                detail = "jeton enregistré",
                timestamp = 42L,
            ),
        )
        val events = database.deviceEventDao().observeRecent(10).first()
        assertEquals(1, events.size)
        assertEquals("PAIRED", events.first().type)

        database.receivedFileDao().insert(
            ReceivedFileEntity(
                fileName = "photo.jpg",
                sizeBytes = 3,
                receivedAt = 1L,
                senderId = null,
            ),
        )
        assertEquals(1, database.receivedFileDao().count())
    }
}
