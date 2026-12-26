package com.rfwalker.core.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanBudgetTest {
    private fun ScanBudget.scan(now: Long, platformAccepts: Boolean = true): ScanDecision {
        val d = decide(now)
        if (d is ScanDecision.Go) report(now, platformAccepts, d.probe)
        return d
    }

    private fun fillBucket(b: ScanBudget) {
        listOf(0L, 5_000, 10_000, 15_000).forEach { assertEquals(ScanDecision.Go(false), b.scan(it)) }
    }

    @Test fun platformSaysThrottleOffMeansNoLimitAndNoBanner() {
        val b = ScanBudget()
        b.platformReports(throttleEnabled = false)
        fillBucket(b)
        assertEquals(ScanDecision.Go(false), b.decide(20_000)) // 5th scan in the window: not a probe, just allowed
        assertFalse(b.isThrottled(20_000))
    }

    @Test fun platformSaysThrottleOnMeansNoProbes() {
        val b = ScanBudget()
        b.platformReports(throttleEnabled = true)
        fillBucket(b)
        assertEquals(ScanDecision.Wait(120_000), b.decide(20_000)) // no over-budget probe: the platform already told us
        assertTrue(b.isThrottled(20_000)) // the limit is known, so the countdown banner is honest
    }

    @Test fun platformOnOverridesASavedOffFinding() {
        val b = ScanBudget()
        b.restoreThrottlingOff()
        b.platformReports(throttleEnabled = true)
        assertFalse(b.throttlingOff)
    }

    @Test fun fourScansThenWaitUntilOldestExpires() {
        val b = ScanBudget()
        fillBucket(b)
        b.report(20_000, false, true) // pretend a probe was refused, so we are in plain throttled mode
        assertEquals(ScanDecision.Wait(120_000), b.decide(30_000))
        assertTrue(b.isThrottled(30_000))
        assertEquals(120_000, b.nextAllowedAtMs(30_000))
    }

    @Test fun tokenFreesWhenOldestLeavesWindow() {
        val b = ScanBudget()
        fillBucket(b)
        b.report(20_000, false, true)
        assertEquals(ScanDecision.Go(false), b.decide(120_000))
        assertFalse(b.isThrottled(120_000))
    }

    @Test fun noOverBudgetCallWhileThrottlingIsOn() {
        val b = ScanBudget()
        var calls = 0
        var t = 0L
        while (t <= 600_000) {
            val d = b.decide(t)
            if (d is ScanDecision.Go) {
                calls++
                // Platform honours the real limit: refuse when 4 already accepted in the last 120 s.
                b.report(t, platformAccepts(t), d.probe)
            }
            t += 5_000
        }
        // 4 per 120 s window -> at most 20 accepted in 600 s, none refused except probes
        assertTrue(calls >= 20)
        assertFalse(b.throttlingOff)
    }

    private val platformLog = ArrayDeque<Long>()
    private fun platformAccepts(now: Long): Boolean {
        while (platformLog.isNotEmpty() && now - platformLog.first() >= 120_000) platformLog.removeFirst()
        return if (platformLog.size < 4) { platformLog.addLast(now); true } else false
    }

    @Test fun refusedProbeKeepsThrottlingOnAndLimitsProbes() {
        val b = ScanBudget()
        fillBucket(b)
        assertEquals(ScanDecision.Go(true), b.decide(20_000))
        b.report(20_000, false, true)
        assertFalse(b.throttlingOff)
        // Next probe not before 300 s later; until then we wait for a token.
        assertEquals(ScanDecision.Wait(120_000), b.decide(25_000))
    }

    @Test fun sixAcceptedProbesInARowMeansThrottlingOff() {
        val b = ScanBudget()
        fillBucket(b)
        var t = 20_000L
        repeat(6) {
            assertFalse(b.throttlingOff)
            assertEquals(ScanDecision.Go(true), b.scan(t))
            t += 5_000
        }
        assertTrue(b.throttlingOff)
        assertFalse(b.isThrottled(t))
        assertEquals(ScanDecision.Go(false), b.decide(t))
        assertEquals(t, b.nextAllowedAtMs(t))
    }

    @Test fun refusalWhileOffRedetects() {
        val b = ScanBudget()
        fillBucket(b)
        var t = 20_000L
        repeat(6) { b.scan(t); t += 5_000 }
        assertTrue(b.throttlingOff)
        b.report(t, false, false)
        assertFalse(b.throttlingOff)
        assertTrue(b.isThrottled(t))
        assertTrue(b.decide(t + 1_000) is ScanDecision.Wait)
    }

    @Test fun refusalWithEmptyBucketBacksOffBriefly() {
        val b = ScanBudget()
        b.report(1_000, false, false) // platform refused although we thought we had tokens
        assertEquals(ScanDecision.Wait(31_000), b.decide(2_000))
        assertEquals(ScanDecision.Go(false), b.decide(31_000))
    }

    @Test fun probeStreakResetsOnRefusal() {
        val b = ScanBudget()
        fillBucket(b)
        b.scan(20_000); b.scan(25_000); b.scan(30_000) // 3 accepted probes
        b.report(35_000, false, true)
        assertFalse(b.throttlingOff)
        // after the refusal 5 more accepted probes would still not reach 6 in a row
        b.reset()
        assertFalse(b.throttlingOff)
    }

    @Test fun noBannerWhileProbesAreBeingAccepted() {
        val b = ScanBudget()
        fillBucket(b)
        b.scan(20_000) // first accepted probe
        assertFalse(b.isThrottled(21_000))
    }

    /** S24 log 2026-11-05 08:02:11: banner shown with throttling off, before any scan had been refused. */
    @Test fun noBannerBeforeAnyRefusal() {
        val b = ScanBudget()
        fillBucket(b)
        assertFalse(b.isThrottled(16_000)) // own counter full, but Android has not refused anything
        assertEquals(ScanDecision.Go(true), b.decide(20_000))
    }

    @Test fun bannerOnceAndroidRefusesAndInLaterWindows() {
        val b = ScanBudget()
        fillBucket(b)
        b.scan(20_000, platformAccepts = false) // throttling is on: the probe is refused
        assertTrue(b.isThrottled(21_000))
        // Next window: 4 more scans fill the counter; throttling is now known to be on, so the banner shows at once.
        listOf(120_000L, 125_000, 130_000, 135_000).forEach { assertEquals(ScanDecision.Go(false), b.scan(it)) }
        assertTrue(b.isThrottled(136_000))
    }

    @Test fun restoredOffFindingMeansNoBannerAndNoProbing() {
        val b = ScanBudget()
        b.restoreThrottlingOff()
        fillBucket(b)
        assertFalse(b.isThrottled(16_000))
        assertEquals(ScanDecision.Go(false), b.scan(20_000)) // a normal scan, not a probe
        assertTrue(b.throttlingOff)
    }

    @Test fun restoredOffFindingIsDroppedOnTheFirstRefusal() {
        val b = ScanBudget()
        b.restoreThrottlingOff()
        fillBucket(b)
        b.scan(20_000, platformAccepts = false) // the switch was turned back on since the last run
        assertFalse(b.throttlingOff)
        assertTrue(b.isThrottled(21_000))
        b.restoreThrottlingOff() // a late restore after a refusal must not bring it back
        assertFalse(b.throttlingOff)
    }
}
