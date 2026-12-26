package com.rfwalker.app.di

import com.rfwalker.app.radio.RateStore
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.settings.SettingsRepository
import com.rfwalker.app.settings.ThresholdStore
import com.rfwalker.app.settings.TrackPrefs
import com.rfwalker.app.time.SystemTimeSource
import com.rfwalker.app.ui.TrackSources
import com.rfwalker.app.time.TimeSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

/** Process-lifetime scope for sources and registries. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AppScope

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {
    @Binds abstract fun bindTimeSource(impl: SystemTimeSource): TimeSource
    @Binds abstract fun bindTrackSources(impl: SourceRegistry): TrackSources
    @Binds abstract fun bindThresholdStore(impl: SettingsRepository): ThresholdStore
    @Binds abstract fun bindTrackPrefs(impl: SettingsRepository): TrackPrefs
    @Binds abstract fun bindRateStore(impl: SettingsRepository): RateStore

    companion object {
        @Provides
        @Singleton
        @AppScope
        fun provideAppScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
