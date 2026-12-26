package com.rfwalker.app.recording

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.rfwalker.app.MainActivity
import com.rfwalker.app.R
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.SessionKind

/** Recording notifications: the ongoing one of the foreground service, and "Done" when a TIMED session ends. */
object RecordingNotification {
    const val CHANNEL_RECORDING = "recording"
    const val CHANNEL_DONE = "recording_done"
    const val ID_RECORDING = 18
    const val ID_DONE = 19
    const val ACTION_PAUSE = "com.rfwalker.app.action.PAUSE"
    const val ACTION_RESUME = "com.rfwalker.app.action.RESUME"
    const val ACTION_MARK = "com.rfwalker.app.action.MARK"
    const val ACTION_STOP = "com.rfwalker.app.action.STOP"
    const val KEY_MARKER_NOTE = "marker_note"
    const val EXTRA_OPEN = "open"
    const val OPEN_SURVEY = "survey"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RECORDING, "Recording", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a session records"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Recording finished", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A timed session has finished"
                enableVibration(true)
            }
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, OPEN_SURVEY)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(context: Context, action: String, mutable: Boolean = false): PendingIntent =
        PendingIntent.getService(
            context, action.hashCode(), Intent(context, RecordingService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE),
        )

    /** "SIM1 −95 dBm LTE · SIM2 −101 dBm NR · paused" from the live targets. */
    fun liveText(a: RecordingState.Active): String {
        val sims = a.live.targets.filter { it.targetKey.startsWith("CELL:") }.map { "${it.label} ${it.valueText}" }
        val parts = sims.ifEmpty { a.live.targets.take(2).map { "${it.label} ${it.valueText}" } }
        return (
            parts + listOfNotNull(
                if (a.paused) "paused" else null, if (a.lowPower) "low-power" else null,
                a.bleFilteredTo?.let { "Bluetooth: starred only ($it)" },
            )
            )
            .joinToString(" · ").ifEmpty { "Waiting for the first values…" }
    }

    /** [powerNote]: F20b-1 Power saving note (shown as the sub-text and in the expanded text), or null. */
    fun active(context: Context, a: RecordingState.Active, nowWallMs: Long, powerNote: String? = null): android.app.Notification {
        val kind = if (a.kind == SessionKind.TIMED) "Timed" else "Log"
        val text = liveText(a)
        val b = NotificationCompat.Builder(context, CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setContentTitle("$kind · ${a.name}")
            .setContentText(text)
        if (powerNote != null) {
            b.setSubText("Power saving")
                .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n$powerNote"))
        }
        b
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(context))
            .setUsesChronometer(!a.paused)
            .setShowWhen(!a.paused)
        if (a.kind == SessionKind.TIMED) {
            b.setChronometerCountDown(true).setWhen(nowWallMs + (a.remainingS ?: 0) * 1_000L)
        } else {
            b.setWhen(nowWallMs - a.live.activeNs / 1_000_000L)
            if (a.paused) b.addAction(0, "Resume", action(context, ACTION_RESUME))
            else b.addAction(0, "Pause", action(context, ACTION_PAUSE))
            val reply = RemoteInput.Builder(KEY_MARKER_NOTE).setLabel("Note (optional)").build()
            b.addAction(
                NotificationCompat.Action.Builder(0, "Mark", action(context, ACTION_MARK, mutable = true))
                    .addRemoteInput(reply).setAllowGeneratedReplies(false).build()
            )
        }
        b.addAction(0, "Stop", action(context, ACTION_STOP))
        return b.build()
    }

    fun done(context: Context, f: RecordingState.Finished): android.app.Notification {
        val length = f.lengthS?.let { "$it s" } ?: "${f.activeS} s"
        val why = if (f.reason == EndReason.TIMED_DONE) "Done" else "Stopped"
        return NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setContentTitle("$why: ${f.name}, $length")
            .setContentText("Tap to see the result")
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .build()
    }
}
