package com.rfwalker.core.survey

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellFreshnessTest {
    private val s = 1_000_000_000L

    private fun cell(measuredNs: Long?, registered: Boolean = true) = CellObservation(
        CellIdentity(Rat.LTE, "602", "01", 1, 77L, 33, 1300), CellSignal(rsrpDbm = Dbm(-90)), registered, measuredNs, "raw",
    )

    private fun sim(cells: List<CellObservation>, signalMs: Long? = null) = SimCellReading(
        3, 0, "we", null, false, ServiceInfo(true, false, "we"), DisplayOverride.NONE, cells, emptyList(), null,
        signalTimestampMillis = signalMs,
    )

    @Test fun measuredIsTheServingCellsTime() {
        // S24 2026-11-16: neighbours and SignalStrength update every 2-5 s, the serving cell only every 10-15 s.
        // The stored values are the serving cell's, so only its time says when they were measured.
        val r = sim(listOf(cell(5 * s), cell(7 * s, registered = false)), signalMs = 9_000)
        assertEquals(5 * s, CellFreshness.measuredNs(r))
        assertEquals(8 * s, CellFreshness.measuredNs(sim(listOf(cell(5 * s), cell(8 * s)), signalMs = 9_000)))
    }

    @Test fun signalStrengthTimeOnlyWithoutATimedServingCell() {
        assertEquals(4 * s, CellFreshness.measuredNs(sim(emptyList(), signalMs = 4_000)))
        assertEquals(4 * s, CellFreshness.measuredNs(sim(listOf(cell(null), cell(7 * s, registered = false)), signalMs = 4_000)))
    }

    @Test fun noTimeAtAllIsNull() {
        assertNull(CellFreshness.measuredNs(sim(listOf(cell(null)))))
        assertNull(CellFreshness.measuredNs(sim(listOf(cell(7 * s, registered = false)))))
        assertNull(CellFreshness.measuredNs(sim(emptyList())))
    }

    @Test fun freshForTenSecondsThenNot() {
        val r = sim(listOf(cell(100 * s)))
        assertTrue(CellFreshness.isFresh(r, 100 * s))
        assertTrue(CellFreshness.isFresh(r, 110 * s))
        assertFalse(CellFreshness.isFresh(r, 110 * s + 1))
        assertFalse(CellFreshness.isFresh(sim(listOf(cell(null))), 100 * s))
    }

    @Test fun gapsUseDistinctMeasurementTimes() {
        // One row per second, but the platform measured at 0, 2, 4 and 10 s; rows without a time are ignored.
        val measured = listOf(0L, 0L, 2L, 2L, 4L, 4L, 4L, 10L, 10L).map { it * s } + listOf<Long?>(null, null)
        val g = measurementGaps(measured, emptyList())
        assertEquals(4, g.samples)
        assertEquals(6.0, g.maxGapS!!, 1e-9)
        assertEquals(2.0, g.medianIntervalS!!, 1e-9)
    }

    @Test fun gapsSkipPause() {
        val g = measurementGaps(listOf(0L, 2L, 30L, 32L).map { it * s }, listOf(3 * s..29 * s))
        assertEquals(2.0, g.maxGapS!!, 1e-9)
    }
}
