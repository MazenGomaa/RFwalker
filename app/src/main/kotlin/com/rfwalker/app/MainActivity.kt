package com.rfwalker.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.recording.RecordingManager
import com.rfwalker.app.recording.RecordingNotification
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.ui.AppRoot
import com.rfwalker.app.capability.FeatureGateHolder
import com.rfwalker.app.ui.capability.CapabilityViewModel
import com.rfwalker.app.ui.capability.FirstRunFlow
import com.rfwalker.app.ui.MainViewModel
import com.rfwalker.app.ui.theme.RfWalkerTheme
import com.rfwalker.app.ui.theme.isDark
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var recording: RecordingManager
    @Inject lateinit var gates: FeatureGateHolder
    private val openSurvey = MutableStateFlow(0L)

    private fun handle(intent: Intent?) {
        if (intent?.getStringExtra(RecordingNotification.EXTRA_OPEN) == RecordingNotification.OPEN_SURVEY) {
            openSurvey.value = SystemClock.elapsedRealtime()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        enableEdgeToEdge()
        RfwLog.i("MainActivity created")
        setContent {
            val vm: MainViewModel = hiltViewModel()
            val theme by vm.theme.collectAsStateWithLifecycle()
            val firstRunDone by gates.firstRunDone.collectAsStateWithLifecycle()
            // F22-3: the bar icons follow the app theme, not the phone's.
            val dark = theme.isDark()
            DisposableEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                onDispose {}
            }
            RfWalkerTheme(theme) {
                // First install: the capability check runs before any screen (and before any radio starts).
                if (firstRunDone) AppRoot(vm, onExit = ::exitApp, openSurvey = openSurvey, gateFlow = gates.gate)
                else FirstRunFlow(hiltViewModel<CapabilityViewModel>())
            }
        }
    }

    /**
     * Menu > Exit: close the screen, drop the task from Recents, then end the process so no source, timer or
     * coroutine of the app keeps running. The short delay lets the screens dispose and stop their sources first.
     */
    private fun exitApp() {
        RfwLog.i("Exit chosen from the menu")
        // A running recording is stopped first (stats stored), so Exit never leaves an interrupted session.
        val recordingRuns = recording.isRecording
        if (recordingRuns) recording.stop()
        finishAndRemoveTask()
        Handler(Looper.getMainLooper()).postDelayed(
            { Process.killProcess(Process.myPid()) }, if (recordingRuns) EXIT_RECORDING_DELAY_MS else EXIT_DELAY_MS,
        )
    }

    private companion object {
        const val EXIT_DELAY_MS = 500L
        const val EXIT_RECORDING_DELAY_MS = 3_000L
    }

    override fun onStart() { super.onStart(); RfwLog.i("App in foreground") }
    override fun onStop() { super.onStop(); RfwLog.i("App in background") }
}
