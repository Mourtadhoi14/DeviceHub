package dev.devicehub.companion.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.devicehub.companion.server.CompanionServerControllerImpl
import dev.devicehub.domain.repository.CompanionServerController
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class CompanionModule {
    @Binds
    @Singleton
    abstract fun bindCompanionServerController(
        impl: CompanionServerControllerImpl,
    ): CompanionServerController
}
