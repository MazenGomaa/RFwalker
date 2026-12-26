package com.rfwalker.app.settings

import com.rfwalker.core.track.TrackMode
import kotlinx.coroutines.flow.Flow

/** The remembered Fast / Smooth choice of the Track screen ([SettingsRepository] in the app, a fake in tests). */
interface TrackPrefs {
    val trackMode: Flow<TrackMode>
    suspend fun setTrackMode(mode: TrackMode)
}
