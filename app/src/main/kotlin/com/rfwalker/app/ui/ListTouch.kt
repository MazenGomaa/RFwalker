package com.rfwalker.app.ui

import android.os.SystemClock
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Row order held this long after the last touch. */
private const val HOLD_ORDER_MS = 2_000L

/**
 * Whether a list that re-sorts itself is in use, so its rows must stay put: a finger is on it, or was a moment ago.
 * Plain fields on purpose, not Compose state: the list asks when new values arrive, so an event needs no redraw.
 */
internal class ListTouch {
    private var pressed = false
    private var lastMs = 0L

    fun onEvent(down: Boolean, nowMs: Long) {
        pressed = down
        lastMs = nowMs
    }

    fun holdsOrder(nowMs: Long): Boolean = pressed || nowMs - lastMs < HOLD_ORDER_MS
}

/** Reports every pointer event on this list to [touch]. Consumes nothing: rows and scrolling still get every event. */
internal fun Modifier.trackTouch(touch: ListTouch): Modifier = pointerInput(touch) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            touch.onEvent(e.changes.any { it.pressed }, SystemClock.uptimeMillis())
        }
    }
}
