package com.rfwalker.app.recording

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Build 20b, F20-7: the recording notification was re-posted every 2 s, flooding the debug log. */
class NotificationPacerTest {
    @Test fun firstPostAlwaysGoes() {
        assertTrue(NotificationPacer().shouldPost(0, "k", "SIM1 -95", screenOn = true, force = false))
    }

    @Test fun sameTextIsNotPostedAgain() {
        val p = NotificationPacer()
        assertTrue(p.shouldPost(0, "k", "SIM1 -95", true, false))
        assertFalse(p.shouldPost(60_000, "k", "SIM1 -95", true, false))
    }

    @Test fun newTextWaitsForTheMinimumGap() {
        val p = NotificationPacer(minGapMs = 10_000)
        assertTrue(p.shouldPost(0, "k", "a", true, false))
        assertFalse(p.shouldPost(2_000, "k", "b", true, false))
        assertFalse(p.shouldPost(9_999, "k", "b", true, false))
        assertTrue(p.shouldPost(10_000, "k", "b", true, false))
    }

    @Test fun screenOffPostsOnlyStateChanges() {
        val p = NotificationPacer()
        assertTrue(p.shouldPost(0, "running", "a", true, false))
        assertFalse(p.shouldPost(60_000, "running", "b", screenOn = false, force = false))
        assertTrue(p.shouldPost(61_000, "paused", "b", screenOn = false, force = false))
    }

    @Test fun stateChangeAndForceGoAtOnce() {
        val p = NotificationPacer()
        assertTrue(p.shouldPost(0, "running", "a", true, false))
        assertTrue(p.shouldPost(500, "paused", "a", true, false))
        assertTrue(p.shouldPost(600, "paused", "a", true, force = true))
    }
}
