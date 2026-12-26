package com.rfwalker.core.survey

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionExtrasTest {
    private var t = 0L
    private fun s(rat: Rat?, pci: Int? = 10, channel: Int? = 1300, cellId: Long? = null) =
        CellSample(++t * 1_000_000_000L, rat, if (rat == null) null else pci, if (rat == null) null else channel, if (rat == null) null else cellId)

    @Test fun ratShareAndNoService() {
        val e = cellularExtras(listOf(s(Rat.LTE), s(Rat.LTE), s(null), s(Rat.GSM, pci = null, cellId = 5L)))
        assertEquals(4, e.samples)
        assertEquals(50.0, e.ratSharePct.getValue("LTE"), 1e-9)
        assertEquals(25.0, e.ratSharePct.getValue("NONE"), 1e-9)
        assertEquals(25.0, e.ratSharePct.getValue("GSM"), 1e-9)
        assertEquals(25.0, e.noServicePct, 1e-9)
    }

    @Test fun handoverCount() {
        val e = cellularExtras(listOf(10, 10, 20, 20, 10).map { s(Rat.LTE, pci = it) })
        assertEquals(2, e.handovers)
        assertEquals(2, e.distinctCells)
    }

    @Test fun samplesSortedBeforeCounting() {
        val a = s(Rat.LTE, pci = 10); val b = s(Rat.LTE, pci = 20); val c = s(Rat.LTE, pci = 10)
        assertEquals(2, cellularExtras(listOf(c, a, b)).handovers)
    }

    @Test fun noServiceBreakIsNotHandover() {
        assertEquals(0, cellularExtras(listOf(s(Rat.LTE, pci = 10), s(null), s(Rat.LTE, pci = 20))).handovers)
    }

    @Test fun nsaFlickerOnSameAnchorIsNotHandover() {
        // NR leg appears and drops on the same LTE anchor: a RAT change, not a cell change.
        val e = cellularExtras(listOf(s(Rat.LTE, pci = 33, cellId = 77L), s(Rat.NR, pci = 33, cellId = 77L), s(Rat.LTE, pci = 33, cellId = 77L)))
        assertEquals(0, e.handovers)
        assertEquals(1, e.distinctCells)
    }

    @Test fun samplesWithoutIdentityAreNotHandovers() {
        assertEquals(0, cellularExtras(listOf(s(Rat.LTE, pci = null), s(Rat.LTE, pci = 20))).handovers)
    }

    @Test fun mostSeenCell() {
        val e = cellularExtras(listOf(s(Rat.LTE, 10, 1300), s(Rat.LTE, 20, 6300), s(Rat.LTE, 20, 6300), s(null)))
        assertEquals(20, e.mostSeenPci)
        assertEquals(6300, e.mostSeenChannel)
    }

    @Test fun emptySamples() {
        val e = cellularExtras(emptyList())
        assertEquals(0, e.samples)
        assertTrue(e.ratSharePct.isEmpty())
        assertEquals(0.0, e.noServicePct, 1e-9)
        assertEquals(0, e.distinctCells)
        assertNull(e.mostSeenPci); assertNull(e.mostSeenChannel)
        assertEquals(0, e.handovers)
    }

    @Test fun cellSampleFromReadingUsesAnchorInNsa() {
        val lte = CellObservation(CellIdentity(Rat.LTE, "602", "01", 1, 77L, 33, 1300), CellSignal(rsrpDbm = Dbm(-90)), true, null, "raw")
        val r = SimCellReading(3, 0, "we", null, false, null, DisplayOverride.NR_NSA, listOf(lte),
            listOf(CellSignalLeg(Rat.NR, CellSignal(rsrpDbm = Dbm(-100)))), null)
        val c = CellSample.of(r, 5L)
        assertEquals(CellSample(5L, Rat.NR, 33, 1300, 77L), c)
    }

    @Test fun cellSampleNoService() {
        val r = SimCellReading(3, 0, "we", null, false, null, DisplayOverride.NONE, emptyList(), emptyList(), null)
        assertEquals(CellSample(5L, null, null, null, null), CellSample.of(r, 5L))
    }

    @Test fun ssidBestByMedian() {
        val e = ssidExtras(mapOf(
            "aa:01" to listOf(-70.0, -72.0, -71.0),
            "aa:02" to listOf(-60.0, -62.0, -61.0),
            "aa:03" to listOf(-40.0),
        ))
        assertEquals("aa:02", e.bestBssid)
        assertEquals(-61.0, e.bestMedianDbm!!, 1e-9)
        assertEquals(3, e.bssidsSeen)
    }

    @Test fun ssidFewValuesBestOnlyWhenNoneHasThree() {
        val e = ssidExtras(mapOf("aa:01" to listOf(-70.0), "aa:02" to listOf(-60.0, -62.0)))
        assertEquals("aa:02", e.bestBssid)
        assertEquals(-61.0, e.bestMedianDbm!!, 1e-9)
    }

    @Test fun ssidEmpty() {
        val e = ssidExtras(emptyMap())
        assertNull(e.bestBssid); assertNull(e.bestMedianDbm); assertEquals(0, e.bssidsSeen)
    }

    @Test fun extrasJson() {
        val e = CellularExtras(2, linkedMapOf("LTE" to 50.0, "NONE" to 50.0), 50.0, 1, 10, 1300, 0)
        assertEquals(
            """{"samples":2,"ratSharePct":{"LTE":50.0,"NONE":50.0},"noServicePct":50.0,"distinctCells":1,"mostSeenPci":10,"mostSeenChannel":1300,"handovers":0}""",
            e.toJson(),
        )
        assertEquals("""{"bestBssid":null,"bestMedianDbm":null,"bssidsSeen":0}""", SsidExtras(null, null, 0).toJson())
    }

    @Test fun cellularExtrasRoundTrip() {
        val e = CellularExtras(2, linkedMapOf("LTE" to 50.0, "NONE" to 50.0), 50.0, 1, 10, 1300, 0)
        assertEquals(e, cellularExtrasFromJson(e.toJson()))
        val empty = CellularExtras(0, emptyMap(), 0.0, 0, null, null, 0)
        assertEquals(empty, cellularExtrasFromJson(empty.toJson()))
    }

    @Test fun ssidExtrasRoundTrip() {
        val e = SsidExtras("aa:bb:cc:dd:ee:ff", -61.5, 3)
        assertEquals(e, ssidExtrasFromJson(e.toJson()))
        assertEquals(SsidExtras(null, null, 0), ssidExtrasFromJson(SsidExtras(null, null, 0).toJson()))
    }

    @Test fun extrasFromBadJsonIsNull() {
        assertNull(cellularExtrasFromJson("{"))
        assertNull(cellularExtrasFromJson("""{"bestBssid":null}"""))
        assertNull(ssidExtrasFromJson("not json"))
    }
}
