package com.rfwalker.app.recording

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.EndReason
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service (type location) while a session records: it keeps the process alive with the screen off, holds
 * a partial wake lock, shows the notification and turns its buttons into [RecordingManager] calls. The recording
 * itself lives in the manager; this service stops itself as soon as the state leaves Active. Not sticky: after a
 * process death nothing restarts on its own (the session is closed as Interrupted on the next app start).
 */
@AndroidEntryPoint
class RecordingService : Service() {
    @Inject lateinit var manager: RecordingManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var foreground = false
    private val pacer = NotificationPacer()
    private var screenOn = true

    /** Screen off/on while recording: the manager limits the BLE scan to starred devices with the screen off. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> { RfwLog.i("Recording: screen off"); screenOn = false; manager.setScreenOn(false) }
                Intent.ACTION_SCREEN_ON -> {
                    RfwLog.i("Recording: screen on"); screenOn = true; manager.setScreenOn(true)
                    (manager.state.value as? RecordingState.Active)?.let { post(it, force = false) }
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    (manager.state.value as? RecordingState.Active)?.let { post(it, force = false) }
                }
            }
        }
    }
    private var screenReceiverOn = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        RecordingNotification.createChannels(this)
        scope.launch { manager.state.collect(::onState) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val a = manager.state.value as? RecordingState.Active
        if (a == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        goForeground(a)
        when (intent?.action) {
            RecordingNotification.ACTION_PAUSE -> manager.pause()
            RecordingNotification.ACTION_RESUME -> manager.resume()
            RecordingNotification.ACTION_STOP -> manager.stop()
            RecordingNotification.ACTION_MARK -> {
                val note = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(RecordingNotification.KEY_MARKER_NOTE)?.toString()
                scope.launch {
                    val n = manager.mark(note)
                    RfwLog.i("Marker $n from the notification")
                    // Re-post so the reply field's spinner ends.
                    (manager.state.value as? RecordingState.Active)?.let { post(it, force = true) }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun goForeground(a: RecordingState.Active) {
        if (foreground) return
        try {
            ServiceCompat.startForeground(
                this, RecordingNotification.ID_RECORDING,
                RecordingNotification.active(this, a, System.currentTimeMillis(), powerNote(a)),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
            foreground = true
            RfwLog.i("Recording service in foreground")
        } catch (e: Exception) {
            // Location permission missing or a start from the background: record on while the app is open.
            RfwLog.w("Recording service could not go foreground: $e")
        }
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rfwalker:recording").apply {
            setReferenceCounted(false)
            acquire(MAX_WAKE_MS)
        }
        if (!screenReceiverOn) {
            // Screen broadcasts are only delivered to receivers registered at runtime (not exported: system only).
            ContextCompat.registerReceiver(
                this, screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
                    addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenReceiverOn = true
        }
        screenOn = pm.isInteractive
        manager.setScreenOn(screenOn)
    }

    private fun unregisterScreen() {
        if (!screenReceiverOn) return
        runCatching { unregisterReceiver(screenReceiver) }
        screenReceiverOn = false
        // Back to the default for the next session (the next service start reads the real state again).
        manager.setScreenOn(true)
    }

    private fun onState(s: RecordingState) {
        when (s) {
            is RecordingState.Active -> post(s, force = false)
            is RecordingState.Finished -> {
                if (foreground && s.reason == EndReason.TIMED_DONE) { // only for the session this service ran
                    runCatching {
                        getSystemService(NotificationManager::class.java)
                            .notify(RecordingNotification.ID_DONE, RecordingNotification.done(this, s))
                    }
                }
                shutDown()
            }
            RecordingState.Idle -> shutDown()
        }
    }

    /** Paced by [NotificationPacer]: state changes at once, live values at most every 10 s and only with the screen on. */
    private fun post(a: RecordingState.Active, force: Boolean) {
        if (!foreground) return
        val note = powerNote(a)
        val state = listOf(a.paused, a.markers.size, a.bleFilteredTo, note)
        if (!pacer.shouldPost(SystemClock.elapsedRealtime(), state, RecordingNotification.liveText(a), screenOn, force)) return
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(RecordingNotification.ID_RECORDING, RecordingNotification.active(this, a, System.currentTimeMillis(), note))
        }
    }

    /** F20b-1: only when GNSS records in this session (low-power recording always turns GNSS off). */
    private fun powerNote(a: RecordingState.Active): String? {
        val gnss = SourceId.GNSS in a.sources && !a.lowPower
        val note = PowerSaveState.note(this, gnss)?.short
        if (note != lastPowerNote) {
            RfwLog.i("Recording: power saving note ${note ?: "none"}")
            lastPowerNote = note
        }
        return note
    }
    private var lastPowerNote: String? = null

    private fun shutDown() {
        unregisterScreen()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        if (foreground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    override fun onDestroy() {
        unregisterScreen()
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        RfwLog.i("Recording service stopped")
        super.onDestroy()
    }

    companion object {
        /** Safety net only: a LOG can run for hours, the lock is released at stop. */
        private const val MAX_WAKE_MS = 12 * 60 * 60 * 1_000L

        /** Called right after [RecordingManager.start] from the app (in the foreground). */
        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, RecordingService::class.java)) }
                .onFailure { RfwLog.w("Recording service could not start: $it") }
        }
    }
}
