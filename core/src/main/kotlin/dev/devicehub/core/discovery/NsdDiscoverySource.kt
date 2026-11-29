package dev.devicehub.core.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.devicehub.domain.discovery.DiscoveredEndpoint
import dev.devicehub.domain.discovery.LanDiscoverySource
import dev.devicehub.domain.model.Platform
import dev.devicehub.link.LinkContract
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

/**
 * mDNS discovery through Android's NsdManager.
 *
 * DeviceHub Link agents advertise `_devicehub._tcp`; Android TVs advertise
 * `_androidtvremote2._tcp`. Resolved services become [DiscoveredEndpoint]s — purely
 * observational, no connection or trust is established here.
 *
 * Note: NsdManager's `resolveService` is deprecated on API 34+ but remains the only API that
 * returns the host address synchronously on all supported versions (minSdk 26).
 */
@Suppress("DEPRECATION")
class NsdDiscoverySource @Inject constructor(
    @ApplicationContext private val context: Context,
) : LanDiscoverySource {

    override val id: String = "mdns"
    override val displayName: String = "Découverte mDNS (NSD)"

    override val mdnsServiceTypes: List<String> = listOf(
        LinkContract.MDNS_SERVICE_TYPE,
        ANDROID_TV_REMOTE_TYPE,
    )

    override fun discover(): Flow<DiscoveredEndpoint> = callbackFlow {
        val nsd = context.getSystemService(NsdManager::class.java)
        fun report(message: String) = Log.w(TAG, message)

        if (nsd == null) {
            report("Le service de découverte réseau (NSD) est indisponible sur cet appareil.")
            close()
            return@callbackFlow
        }

        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val multicastLock = runCatching {
            wifi?.createMulticastLock("devicehub-mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val listeners = mutableListOf<NsdManager.DiscoveryListener>()

        mdnsServiceTypes.forEach { serviceType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(registeredType: String) = Unit

                override fun onServiceFound(service: NsdServiceInfo) {
                    if (service.serviceType != serviceType) return
                    runCatching {
                        nsd.resolveService(service, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                                report("Résolution mDNS impossible (${serviceInfo.serviceName}, code $errorCode).")
                            }

                            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                val host = serviceInfo.host?.hostAddress ?: return
                                val attributes = serviceInfo.attributes.orEmpty().mapValues { (_, value) ->
                                    runCatching { String(value, Charsets.UTF_8) }.getOrDefault("")
                                }
                                val endpoint = toEndpoint(serviceInfo, host, attributes, serviceType)
                                trySend(endpoint)
                            }
                        })
                    }.onFailure { report("Résolution mDNS impossible : ${it.message}") }
                }

                override fun onServiceLost(service: NsdServiceInfo) = Unit

                override fun onDiscoveryStopped(serviceType: String) = Unit

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    report("Démarrage mDNS impossible pour $serviceType (code $errorCode).")
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
            listeners += listener
            runCatching { nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener) }
                .onFailure { report("mDNS indisponible pour $serviceType : ${it.message}") }
        }

        awaitClose {
            listeners.forEach { listener ->
                runCatching { nsd.stopServiceDiscovery(listener) }
            }
            runCatching { multicastLock?.release() }
        }
    }.flowOn(Dispatchers.IO)

    private fun toEndpoint(
        info: NsdServiceInfo,
        host: String,
        attributes: Map<String, String>,
        serviceType: String,
    ): DiscoveredEndpoint {
        val isTv = serviceType == ANDROID_TV_REMOTE_TYPE
        val platform = when {
            isTv -> Platform.ANDROID_TV
            else -> Platform.fromWire(attributes["platform"]).takeIf { it != Platform.UNKNOWN }
                ?: Platform.ANDROID
        }
        return DiscoveredEndpoint(
            serviceName = attributes["name"]?.takeIf { it.isNotBlank() } ?: info.serviceName,
            host = host,
            port = info.port,
            platformHint = platform,
            connectorId = if (isTv) "android-tv" else "devicehub-link",
            sourceId = id,
            attributes = attributes + mapOf("serviceType" to serviceType),
        )
    }

    private companion object {
        const val TAG = "DeviceHubNsd"
        const val ANDROID_TV_REMOTE_TYPE = "_androidtvremote2._tcp."
    }
}
