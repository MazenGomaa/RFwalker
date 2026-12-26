package com.rfwalker.app.settings

import androidx.compose.runtime.staticCompositionLocalOf
import com.rfwalker.app.di.AppScope
import com.rfwalker.core.quality.ThresholdSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** Where the edited thresholds are kept (DataStore key `quality_thresholds_json`; a fake in tests). */
interface ThresholdStore {
    val thresholdsJson: Flow<String?>
    suspend fun setThresholdsJson(json: String)
}

/**
 * The quality thresholds in force, for the whole app (build 23a). Composables read them through [LocalThresholds];
 * a bad stored entry falls back to its default ([ThresholdSet.parse]), so startup never fails on it.
 */
@Singleton
class ThresholdHolder @Inject constructor(
    private val store: ThresholdStore,
    @AppScope scope: CoroutineScope,
) {
    val thresholds: StateFlow<ThresholdSet> =
        store.thresholdsJson.map { ThresholdSet.parse(it) }.stateIn(scope, SharingStarted.Eagerly, ThresholdSet.DEFAULTS)

    suspend fun set(s: ThresholdSet) { store.setThresholdsJson(s.toJson()) }
}

val LocalThresholds = staticCompositionLocalOf { ThresholdSet.DEFAULTS }
