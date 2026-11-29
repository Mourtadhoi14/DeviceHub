package dev.devicehub.core.di

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.devicehub.core.database.AutomationDao
import dev.devicehub.core.database.DeviceDao
import dev.devicehub.core.database.DeviceEventDao
import dev.devicehub.core.database.DeviceHubDatabase
import dev.devicehub.core.database.PluginDao
import dev.devicehub.core.database.ReceivedFileDao
import dev.devicehub.core.security.TokenVault
import dev.devicehub.domain.repository.DeviceTokenStore
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object CoreModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): DeviceHubDatabase =
        Room.databaseBuilder(context, DeviceHubDatabase::class.java, DeviceHubDatabase.NAME)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideDeviceDao(database: DeviceHubDatabase): DeviceDao = database.deviceDao()

    @Provides
    fun provideDeviceEventDao(database: DeviceHubDatabase): DeviceEventDao = database.deviceEventDao()

    @Provides
    fun provideAutomationDao(database: DeviceHubDatabase): AutomationDao = database.automationDao()

    @Provides
    fun providePluginDao(database: DeviceHubDatabase): PluginDao = database.pluginDao()

    @Provides
    fun provideReceivedFileDao(database: DeviceHubDatabase): ReceivedFileDao = database.receivedFileDao()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(
        @IoDispatcher dispatcher: CoroutineDispatcher,
    ): CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher)

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CoreBindings {
    @Binds
    @Singleton
    abstract fun bindDeviceTokenStore(vault: TokenVault): DeviceTokenStore
}
