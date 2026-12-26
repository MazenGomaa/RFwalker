package com.rfwalker.app

import android.app.Application
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.debug.installCrashRecorder
import com.rfwalker.app.di.AppScope
import com.rfwalker.app.recording.SessionLifecycle
import com.rfwalker.app.settings.SettingsRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class RfWalkerApp : Application() {
    @Inject lateinit var lifecycle: SessionLifecycle
    @Inject @AppScope lateinit var appScope: CoroutineScope
    @Inject lateinit var settings: SettingsRepository

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder(this)
        // Until DataStore answers, RfwLog keeps its build-type default.
        appScope.launch { settings.debugLog.collect { RfwLog.enabled = it } }
        RfwLog.i("App process started")
        // A new process never has a recording running (the service is not sticky), so every open session was
        // interrupted: close it with stats from what was saved. Nothing restarts on its own.
        val processStartWallMs = System.currentTimeMillis()
        appScope.launch {
            runCatching { lifecycle.recoverInterrupted(skipId = null, startedBeforeWallMs = processStartWallMs) }
                .onSuccess { if (it > 0) RfwLog.i("Closed $it interrupted session(s)") }
                .onFailure { RfwLog.w("Interrupted-session recovery failed: $it") }
        }
    }
}
