package com.rfwalker.app.ui

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Build 24d task 5: rows stay put under a finger, and pointer events (S Pen hover too) do not redraw the page. */
class ListTouchTest {
    private val touch = ListTouch()

    @Test fun notHeldBeforeTheFirstTouch() {
        assertFalse(touch.holdsOrder(10_000))
    }

    @Test fun heldWhileAFingerRestsOnTheList() {
        touch.onEvent(down = true, nowMs = 10_000)
        assertTrue(touch.holdsOrder(60_000))
    }

    @Test fun heldTwoSecondsAfterTheLift() {
        touch.onEvent(down = true, nowMs = 10_000)
        touch.onEvent(down = false, nowMs = 11_000)
        assertTrue(touch.holdsOrder(12_999))
        assertFalse(touch.holdsOrder(13_000))
    }

    @Test fun heldWhileAPenHovers() {
        touch.onEvent(down = false, nowMs = 10_000)
        assertTrue(touch.holdsOrder(11_999))
    }

    @Test fun pointerEventsDoNotRedraw() = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val job = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        repeat(5) { yield() } // The loop must run before the first draw: starting it redraws what is already there.
        val composition = Composition(NoNodes, recomposer)
        var now = 10_000L
        var draws = 0
        composition.setContent {
            touch.holdsOrder(now)
            draws++
        }
        // Touch down, moves, lift, then hovering without a touch.
        for (down in List(20) { true } + List(20) { false }) {
            now += 8
            touch.onEvent(down, now)
            Snapshot.sendApplyNotifications()
            repeat(5) { yield() }
            clock.sendFrame(now * 1_000_000)
            repeat(5) { yield() }
        }
        composition.dispose()
        recomposer.cancel()
        job.join()
        assertEquals("only the first composition", 1, draws)
    }

    private object NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }
}
