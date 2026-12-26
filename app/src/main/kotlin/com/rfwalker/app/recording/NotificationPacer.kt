package com.rfwalker.app.recording

/**
 * When to re-post the recording notification (build 20b, F20-7). Each post writes a `NotificationManager` line to
 * the app's logcat and wakes the CPU; posting every 2 s pushed the useful lines out of the debug log. The time
 * itself needs no posts (the notification's chronometer counts on its own).
 * - [force], or a change of [state] (pause, markers, Bluetooth filter): post at once, also with the screen off.
 * - Otherwise only with the screen on, only when the text changed, and at most once per [minGapMs].
 */
class NotificationPacer(private val minGapMs: Long = 10_000L) {
    private var posted = false
    private var lastMs = 0L
    private var lastState: Any? = null
    private var lastText: String? = null

    fun shouldPost(nowMs: Long, state: Any, text: String, screenOn: Boolean, force: Boolean): Boolean {
        val go = force || !posted || state != lastState ||
            (screenOn && text != lastText && nowMs - lastMs >= minGapMs)
        if (go) {
            posted = true
            lastMs = nowMs
            lastState = state
            lastText = text
        }
        return go
    }
}
