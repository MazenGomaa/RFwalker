package com.rfwalker.core.format

import kotlin.math.abs
import kotlin.math.sign

/**
 * Decides whether a horizontal drag that the pager could not use (it is on its first or last page) changes the tab.
 * Fed while the finger is down, decided when it lifts.
 */
class EdgeSwipe(private val thresholdPx: Float) {
    private var sumPx = 0f
    private var side = 0f // sign of the drag past the edge, 0 while there is none
    private var cancelled = false

    /** The first finger went down. */
    fun start() { reset(); cancelled = false }

    /** Drag the pager did not use; negative = the finger moved left. */
    fun onUnused(dxPx: Float) { sumPx += dxPx }

    /** One step of a pager drag. Once the pager used some of it this is a page swipe: only what comes after counts. */
    fun onPager(consumedPx: Float, unusedPx: Float) {
        if (consumedPx != 0f) reset()
        if (unusedPx != 0f && unusedPx * side >= 0f) {
            onUnused(unusedPx)
            side = sign(unusedPx)
        }
    }

    /**
     * Moving back towards the page only relaxes the stretch effect, which takes the drag before the pager reports it.
     * So the way back is read from the finger itself.
     */
    fun onFinger(dxPx: Float) { if (dxPx * side < 0f) onUnused(dxPx) }

    /** A second finger is down: this drag no longer changes the tab, until the next [start]. */
    fun cancel() { cancelled = true }

    /** +1 = next tab, -1 = previous tab, 0 = stay. Starts again from zero. */
    fun release(): Int {
        val sum = sumPx
        reset()
        return if (cancelled || abs(sum) < thresholdPx) 0 else if (sum < 0) 1 else -1
    }

    private fun reset() { sumPx = 0f; side = 0f }
}

/** The item [step] places from [current] in [shown], or null past either end. */
fun <T> neighbour(shown: List<T>, current: T, step: Int): T? {
    val i = shown.indexOf(current)
    return if (i < 0) null else shown.getOrNull(i + step)
}
