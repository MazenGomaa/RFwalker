package com.rfwalker.app.recording

import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.settings.ThresholdHolder
import com.rfwalker.app.capability.FeatureGateHolder
import com.rfwalker.core.capability.allowedSources
import android.content.Context
import com.rfwalker.app.data.RfWalkerDatabase
import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.SourceRates
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.settings.SettingsRepository
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.source.SourceId
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** [RecordingEnv] backed by the settings store and the live sources. */
@Singleton
class AndroidRecordingEnv @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val registry: SourceRegistry,
    private val thresholdHolder: ThresholdHolder,
) : RecordingEnv {
    override suspend fun rememberChoice(sources: Set<SourceId>, timedLengthS: Int?, lowPower: Boolean) {
        settings.setLastSessionSources(sources)
        settings.setLastLowPower(lowPower)
        timedLengthS?.let { settings.setLastTimedLengthS(it) }
    }

    override suspend fun snapshotJson(lowPower: Boolean): String = JsonText.obj(
        "demo" to registry.demoMode.value,
        "lowPower" to lowPower,
        "storeGnssPosition" to settings.storeGnssPosition.first(),
        "cellOffsetsDb" to settings.cellOffsetsDb.first().mapKeys { it.key.toString() },
        "watchedSsids" to settings.watchedSsids.first().sorted(),
        "starredBle" to settings.starredBle.first().toSortedMap(),
        "wifiThrottlingOff" to settings.wifiThrottlingOff.first(),
        "thresholds" to thresholdHolder.thresholds.value.snapshotMap(),
        "rates" to JsonText.parseObject(settings.rateSettings.first().toJson()),
        "appVersion" to runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull(),
    )

    override suspend fun watchedSsids(): Set<String> = settings.watchedSsids.first()
    override suspend fun starredBle(): Map<String, String?> = settings.starredBle.first()
    override suspend fun storeGnssPosition(): Boolean = settings.storeGnssPosition.first()

    override fun simOperators(): Pair<String?, String?> {
        val sims = registry.cellular.readings.replayCache.lastOrNull()?.items.orEmpty()
        return sims.firstOrNull { it.slotIndex == 0 }?.carrier to sims.firstOrNull { it.slotIndex == 1 }?.carrier
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RecordingModule {
    @Binds abstract fun bindStore(impl: SessionLifecycle): SessionStore
    @Binds abstract fun bindEnv(impl: AndroidRecordingEnv): RecordingEnv

    @Binds abstract fun bindStatus(impl: RecordingManager): RecordingStatus

    companion object {
        @Provides
        @Singleton
        fun provideManager(
            store: SessionStore,
            env: RecordingEnv,
            rates: SourceRates,
            registry: SourceRegistry,
            gates: FeatureGateHolder,
            db: RfWalkerDatabase,
            time: TimeSource,
            @AppScope scope: CoroutineScope,
        ): RecordingManager = RecordingManager(
            store,
            newRecorder = {
                Recorder(
                    sources = mapOf(
                        SourceId.CELLULAR to registry.cellular, SourceId.WIFI to registry.wifi,
                        SourceId.BLE to registry.ble, SourceId.GNSS to registry.gnss,
                    ),
                    sink = { rows -> db.recorderDao().writeSecond(rows) },
                    time = time, scope = scope, log = { RfwLog.i(it) },
                )
            },
            env, rates, time, scope,
            allowedSources = { gates.gate.value.withDemo(registry.demoMode.value).allowedSources() },
            applyBleFilter = registry::setBleFilter,
        )
    }
}
