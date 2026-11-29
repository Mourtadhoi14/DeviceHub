package dev.devicehub.data.di

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.devicehub.core.database.AutomationDao
import dev.devicehub.core.database.DeviceDao
import dev.devicehub.core.database.DeviceEventDao
import dev.devicehub.core.database.PluginDao
import dev.devicehub.core.database.ReceivedFileDao
import dev.devicehub.core.discovery.NsdDiscoverySource
import dev.devicehub.core.discovery.UdpBeaconSource
import dev.devicehub.data.connector.DeviceConnectorRegistryImpl
import dev.devicehub.data.repository.AutomationRepositoryImpl
import dev.devicehub.data.repository.DeviceRepositoryImpl
import dev.devicehub.data.repository.DiagnosticsRepositoryImpl
import dev.devicehub.data.repository.DiscoveryRepositoryImpl
import dev.devicehub.data.repository.PairingRepositoryImpl
import dev.devicehub.data.repository.PluginRepositoryImpl
import dev.devicehub.data.repository.RemoteRepositoryImpl
import dev.devicehub.data.repository.SettingsRepositoryImpl
import dev.devicehub.data.repository.TransferRepositoryImpl
import dev.devicehub.domain.automation.AutomationEngine
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.discovery.DiscoveredEndpoint
import dev.devicehub.domain.discovery.LanDiscoverySource
import dev.devicehub.domain.repository.AutomationRepository
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DiagnosticsRepository
import dev.devicehub.domain.repository.DiscoveryRepository
import dev.devicehub.domain.repository.PairingRepository
import dev.devicehub.domain.repository.PluginRepository
import dev.devicehub.domain.repository.RemoteRepository
import dev.devicehub.domain.repository.SettingsRepository
import dev.devicehub.domain.repository.TransferRepository
import dev.devicehub.integration.androidtv.AndroidTvConnector
import dev.devicehub.integration.desktop.DeviceHubLinkConnector
import dev.devicehub.integration.playstation.PlayStationDiscoverySource
import dev.devicehub.link.LinkHttpClient
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object DataProvidesModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideLinkHttpClient(okHttpClient: OkHttpClient): LinkHttpClient = LinkHttpClient(okHttpClient)

    @Provides
    @Singleton
    fun provideLinkConnector(client: LinkHttpClient): DeviceHubLinkConnector = DeviceHubLinkConnector(client)

    @Provides
    @Singleton
    fun provideAndroidTvConnector(): AndroidTvConnector = AndroidTvConnector()

    @Provides
    @Singleton
    fun providePlayStationConnector(): dev.devicehub.integration.playstation.PlayStationConnector =
        dev.devicehub.integration.playstation.PlayStationConnector()

    @Provides
    @Singleton
    fun provideAutomationEngine(): AutomationEngine = AutomationEngine()

    @Provides
    @IntoSet
    fun provideNsdSource(@ApplicationContext context: Context): LanDiscoverySource =
        NsdDiscoverySource(context)

    @Provides
    @IntoSet
    fun provideUdpSource(): LanDiscoverySource = UdpBeaconSource()

    @Provides
    @IntoSet
    fun providePlayStationSource(): LanDiscoverySource = RepeatingPlayStationSource()
}

/** PlayStation consoles answer UDP probes; re-send the probe periodically while listening. */
private class RepeatingPlayStationSource(
    private val delegate: PlayStationDiscoverySource = PlayStationDiscoverySource(windowMs = 3000),
) : LanDiscoverySource {
    override val id: String get() = delegate.id
    override val displayName: String get() = delegate.displayName

    override fun discover(): Flow<DiscoveredEndpoint> = flow {
        while (true) {
            emitAll(delegate.discover())
            delay(REPROBE_DELAY_MS)
        }
    }

    private companion object {
        const val REPROBE_DELAY_MS = 20_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindings {
    @Binds
    @Singleton
    abstract fun bindDeviceRepository(impl: DeviceRepositoryImpl): DeviceRepository

    @Binds
    @Singleton
    abstract fun bindDiscoveryRepository(impl: DiscoveryRepositoryImpl): DiscoveryRepository

    @Binds
    @Singleton
    abstract fun bindPairingRepository(impl: PairingRepositoryImpl): PairingRepository

    @Binds
    @Singleton
    abstract fun bindRemoteRepository(impl: RemoteRepositoryImpl): RemoteRepository

    @Binds
    @Singleton
    abstract fun bindTransferRepository(impl: TransferRepositoryImpl): TransferRepository

    @Binds
    @Singleton
    abstract fun bindDiagnosticsRepository(impl: DiagnosticsRepositoryImpl): DiagnosticsRepository

    @Binds
    @Singleton
    abstract fun bindAutomationRepository(impl: AutomationRepositoryImpl): AutomationRepository

    @Binds
    @Singleton
    abstract fun bindPluginRepository(impl: PluginRepositoryImpl): PluginRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindConnectorRegistry(impl: DeviceConnectorRegistryImpl): DeviceConnectorRegistry
}
