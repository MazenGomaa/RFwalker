package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EdgeSwipeTest {
    private val swipe = EdgeSwipe(thresholdPx = 100f)

    @Test fun pastThresholdLeftIsNext() {
        swipe.onUnused(-60f)
        swipe.onUnused(-50f)
        assertEquals(1, swipe.release())
    }

    @Test fun pastThresholdRightIsPrevious() {
        swipe.onUnused(60f)
        swipe.onUnused(50f)
        assertEquals(-1, swipe.release())
    }

    @Test fun shortDragIsZero() {
        swipe.onUnused(-99f)
        assertEquals(0, swipe.release())
    }

    @Test fun reversedDragCancels() {
        swipe.onUnused(-150f)
        swipe.onUnused(100f)
        assertEquals(0, swipe.release())
    }

    @Test fun releaseResets() {
        swipe.onUnused(-150f)
        swipe.release()
        assertEquals(0, swipe.release())
    }

    @Test fun outAndBackCancels() {
        swipe.onPager(consumedPx = 0f, unusedPx = -150f)
        swipe.onFinger(100f) // the stretch effect takes the way back, the pager reports nothing
        assertEquals(0, swipe.release())
    }

    @Test fun outBackAndOutAgainCounts() {
        swipe.onPager(consumedPx = 0f, unusedPx = -150f)
        swipe.onFinger(100f)
        swipe.onFinger(-70f)
        swipe.onPager(consumedPx = 0f, unusedPx = -70f)
        assertEquals(1, swipe.release())
    }

    @Test fun outwardFingerIsNotCountedTwice() {
        swipe.onPager(consumedPx = 0f, unusedPx = -60f)
        swipe.onFinger(-30f)
        swipe.onPager(consumedPx = 0f, unusedPx = -30f)
        assertEquals(0, swipe.release())
    }

    @Test fun wayBackIsNotCountedTwice() {
        swipe.onPager(consumedPx = 0f, unusedPx = -150f)
        swipe.onFinger(40f)
        swipe.onPager(consumedPx = 0f, unusedPx = 40f)
        assertEquals(1, swipe.release())
    }

    @Test fun fingerInsideThePageCountsNothing() {
        swipe.onFinger(-150f)
        assertEquals(0, swipe.release())
    }

    @Test fun pagerMovementResets() {
        swipe.onPager(consumedPx = 0f, unusedPx = -90f)
        swipe.onPager(consumedPx = -50f, unusedPx = -20f)
        assertEquals(0, swipe.release())
    }

    @Test fun secondFingerCancelsTheWholeDrag() {
        swipe.start()
        swipe.onPager(consumedPx = 0f, unusedPx = -150f)
        swipe.cancel()
        swipe.onPager(consumedPx = 0f, unusedPx = -150f)
        assertEquals(0, swipe.release())
    }

    @Test fun nextDragCountsAfterACancelledOne() {
        swipe.start()
        swipe.cancel()
        swipe.release()
        swipe.start()
        swipe.onPager(consumedPx = 0f, unusedPx = -150f)
        assertEquals(1, swipe.release())
    }

    @Test fun neighbourSkipsNothingInShownList() {
        assertEquals("GNSS", neighbour(listOf("CELL", "WIFI", "GNSS"), "WIFI", 1))
        assertEquals("CELL", neighbour(listOf("CELL", "WIFI", "GNSS"), "WIFI", -1))
    }

    @Test fun neighbourNullAtEnds() {
        assertNull(neighbour(listOf("CELL", "WIFI"), "WIFI", 1))
        assertNull(neighbour(listOf("CELL", "WIFI"), "CELL", -1))
    }
}
