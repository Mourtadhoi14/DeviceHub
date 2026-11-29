package dev.devicehub.companion.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.devicehub.companion.agent.AgentEvents
import dev.devicehub.companion.agent.AgentHttpServer
import dev.devicehub.companion.agent.AgentIdentity
import dev.devicehub.companion.agent.AgentRouter
import dev.devicehub.companion.agent.UdpBeaconBroadcaster
import dev.devicehub.core.database.ReceivedFileEntity
import dev.devicehub.core.database.ReceivedFileDao
import dev.devicehub.core.identity.DeviceIdentity
import dev.devicehub.domain.repository.CompanionServerStatus
import java.net.Inet4Address
import java.net.NetworkInterface
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service hosting the DeviceHub Link companion server. It only opens a local TCP
 * port, requires explicit PIN pairing, and shuts down when the user stops it.
 */
@AndroidEntryPoint
class CompanionService : Service() {

    @Inject
    lateinit var identity: DeviceIdentity

    @Inject
    lateinit var stateHolder: CompanionServerStateHolder

    @Inject
    lateinit var receivedFileDao: ReceivedFileDao

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: AgentHttpServer? = null
    private var beacon: UdpBeaconBroadcaster? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val port = intent?.getIntExtra(EXTRA_PORT, DEFAULT_PORT) ?: DEFAULT_PORT
        startInForeground()
        if (server == null) {
            startServer(port)
        } else {
            stateHolder.update {
            it.copy(
                status = CompanionServerStatus.RUNNING,
                port = server?.boundPort ?: port,
                activePairings = AndroidAgentStorage(this).tokens(System.currentTimeMillis()).size,
            )
        }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        beacon?.stop()
        beacon = null
        server?.stop()
        server = null
        stateHolder.update {
            it.copy(status = CompanionServerStatus.STOPPED, pendingPairingPin = null, pendingPairingExpiresInSeconds = null)
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startServer(requestedPort: Int) {
        stateHolder.update { it.copy(status = CompanionServerStatus.STARTING, port = requestedPort, lastError = null) }
        val storage = AndroidAgentStorage(this)
        storage.pruneExpired(System.currentTimeMillis())
        val events = object : AgentEvents {
            override fun onPairingRequested(pin: String, clientName: String, expiresInSeconds: Int) {
                stateHolder.update {
                    it.copy(
                        pendingPairingPin = pin,
                        pendingPairingExpiresInSeconds = expiresInSeconds,
                    )
                }
                postNotification(
                    title = "Demande d'appairage DeviceHub",
                    text = "Code : $pin — demandé par $clientName. Valable $expiresInSeconds s.",
                )
            }

            override fun onPairingCompleted(clientName: String) {
                val active = runCatching {
                    AndroidAgentStorage(this@CompanionService).tokens(System.currentTimeMillis()).size
                }.getOrDefault(0)
                stateHolder.update {
                    it.copy(activePairings = active, pendingPairingPin = null, pendingPairingExpiresInSeconds = null)
                }
                postNotification(
                    title = "Appareil appairé",
                    text = "$clientName peut maintenant accéder à ce compagnon. Jeton valable 30 jours.",
                )
            }

            override fun onFileReceived(fileName: String, bytes: Long) {
                stateHolder.update { it.copy(filesReceived = it.filesReceived + 1) }
                scope.launch {
                    receivedFileDao.insert(
                        ReceivedFileEntity(
                            fileName = fileName,
                            sizeBytes = bytes,
                            receivedAt = System.currentTimeMillis(),
                            senderId = null,
                        ),
                    )
                }
                postNotification(
                    title = "Fichier reçu",
                    text = "$fileName (${bytes} octets) enregistré dans DeviceHub.",
                )
            }
        }
        val router = AgentRouter(
            identity = AgentIdentity(
                id = identity.id,
                name = identity.displayName,
                platform = "android",
                model = identity.model,
                firmware = Build.VERSION.RELEASE,
            ),
            storage = storage,
            events = events,
        )
        val httpServer = AgentHttpServer(
            router = router,
            scope = scope,
            port = requestedPort,
            onError = { message -> stateHolder.update { it.copy(lastError = message) } },
        )
        try {
            val bound = httpServer.start()
            server = httpServer
            beacon = UdpBeaconBroadcaster(
                id = identity.id,
                name = identity.displayName,
                port = bound,
            ).also { it.start() }
            stateHolder.update {
                it.copy(
                    status = CompanionServerStatus.RUNNING,
                    port = bound,
                    localAddress = localIpv4(),
                    activePairings = storage.tokens(System.currentTimeMillis()).size,
                    lastError = null,
                )
            }
        } catch (failure: Exception) {
            stateHolder.update {
                it.copy(
                    status = CompanionServerStatus.ERROR,
                    lastError = "Impossible d'ouvrir le port $requestedPort : ${failure.message}",
                )
            }
            stopSelf()
        }
    }

    private fun startInForeground() {
        val notification = buildNotification("Serveur compagnon DeviceHub actif")
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    private fun postNotification(title: String, text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.notify(
                NOTIFICATION_ID + (System.currentTimeMillis() % 1000).toInt(),
                buildNotification("$title — $text"),
            )
        }
    }

    private fun buildNotification(content: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("DeviceHub")
            .setContentText(content)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Serveur compagnon", NotificationManager.IMPORTANCE_LOW)
        channel.description = "État du serveur DeviceHub local et appairages entrants"
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun localIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    companion object {
        const val EXTRA_PORT = "extra_port"
        const val DEFAULT_PORT = 8787
        const val CHANNEL_ID = "devicehub_companion"
        private const val NOTIFICATION_ID = 4201
    }
}
