package com.rfwalker.app.capability

import com.rfwalker.core.capability.CapabilityReport
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.Override
import com.rfwalker.core.capability.ProbeKeys as K
import com.rfwalker.core.capability.ProbeValue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A restart is offered only when what is saved would turn some feature on or off compared with this run. */
class PendingChangesTest {
    private fun report(rtt: Boolean, wallMs: Long = 1L) = CapabilityReport(
        CapabilityReport.SCHEMA, wallMs, "0.0.1 (1)", 34, "test",
        mapOf(K.PM_WIFI to ProbeValue.Bool(true), K.PM_WIFI_RTT to ProbeValue.Bool(rtt)),
    )

    private val running = savedGate(report(rtt = false), emptyMap())

    @Test fun sameAsStartupIsNotPending() {
        assertFalse(pendingRestart(running, savedGate(report(rtt = false), emptyMap())))
    }

    @Test fun overrideChangeIsPending() {
        assertTrue(pendingRestart(running, savedGate(report(rtt = false), mapOf(Feature.WIFI_DIRECT to Override.OFF))))
        assertTrue(pendingRestart(running, savedGate(report(rtt = false), mapOf(Feature.WIFI_RTT to Override.ON))))
    }

    @Test fun newReportIsPending() {
        assertTrue(pendingRestart(running, savedGate(report(rtt = true, wallMs = 2L), emptyMap())))
    }

    @Test fun newReportWithSameResultsIsNotPending() {
        assertFalse(pendingRestart(running, savedGate(report(rtt = false, wallMs = 2L), emptyMap())))
    }

    @Test fun overrideBackToStartupIsNotPending() {
        // Forcing on a feature that is already on changes nothing in this run.
        assertFalse(pendingRestart(running, savedGate(report(rtt = false), mapOf(Feature.WIFI_DIRECT to Override.ON))))
        // Cut then set back to Auto.
        assertFalse(pendingRestart(running, savedGate(report(rtt = false), mapOf(Feature.WIFI_RTT to Override.AUTO))))
    }

    @Test fun noReportSavesAllOn() {
        assertTrue(savedGate(null, emptyMap()).cut().isEmpty())
        assertTrue(savedGate(null, mapOf(Feature.WIFI_RTT to Override.OFF)).cut() == listOf(Feature.WIFI_RTT))
    }

    @Test fun appliedFollowsFirstRun() = kotlinx.coroutines.runBlocking {
        val h = FeatureGateHolder(FakeCapabilityStore())
        h.finishFirstRun(report(rtt = false))
        // The first-run report is in force, so it is not a pending change.
        assertFalse(pendingRestart(h.gate.value, savedGate(h.applied.value.report, h.applied.value.overrides)))
        assertTrue(h.applied.value.report != null)
    }
}
