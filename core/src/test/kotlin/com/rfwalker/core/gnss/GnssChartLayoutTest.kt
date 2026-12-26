package com.rfwalker.core.gnss

import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.units.DbHz
import org.junit.Assert.assertEquals
import org.junit.Test

class GnssChartLayoutTest {
    private val l1 = 1575.42e6
    private val l5 = 1176.45e6

    private fun sat(c: Constellation, svid: Int, hz: Double? = l1) =
        GnssSatReading(svid, c, DbHz(30.0), false, 30f, 120f, carrierFreqHz = hz)

    @Test fun groupsByConstellationThenSatelliteWithL1First() {
        val g = GnssChartLayout.groups(
            listOf(
                sat(Constellation.GALILEO, 4),
                sat(Constellation.GPS, 11, l5),
                sat(Constellation.GPS, 6),
                sat(Constellation.GPS, 11, l1),
            ),
        )
        assertEquals(listOf(Constellation.GPS, Constellation.GALILEO), g.map { it.constellation })
        assertEquals(listOf(6, 11), g[0].sats.map { it.svid })
        assertEquals(listOf(l1, l5), g[0].sats[1].signals.map { it.carrierFreqHz })
    }

    @Test fun unknownFrequencyGoesLast() {
        val s = GnssChartLayout.groups(listOf(sat(Constellation.GPS, 3, null), sat(Constellation.GPS, 3, l5))).single().sats.single()
        assertEquals(listOf(l5, null), s.signals.map { it.carrierFreqHz })
    }

    @Test fun emptyInputGivesNoGroups() = assertEquals(emptyList<ConstellationBars>(), GnssChartLayout.groups(emptyList()))

    @Test fun labelGoesRightWhenFree() {
        val b = GnssChartLayout.placeLabel(100f, 100f, 5f, 20f, 10f, emptyList(), pad = 0f)
        assertEquals(Box(105f, 95f, 125f, 105f), b)
    }

    @Test fun labelMovesLeftWhenRightIsTaken() {
        val b = GnssChartLayout.placeLabel(100f, 100f, 5f, 20f, 10f, listOf(Box(106f, 90f, 140f, 110f)), pad = 0f)
        assertEquals(Box(75f, 95f, 95f, 105f), b)
    }

    @Test fun labelFallsBackToRightWhenAllSidesTaken() {
        val b = GnssChartLayout.placeLabel(100f, 100f, 5f, 20f, 10f, listOf(Box(0f, 0f, 200f, 200f)), pad = 0f)
        assertEquals(Box(105f, 95f, 125f, 105f), b)
    }

    @Test fun touchingBoxesDoNotIntersect() {
        assertEquals(false, Box(0f, 0f, 10f, 10f).intersects(Box(10f, 0f, 20f, 10f)))
        assertEquals(true, Box(0f, 0f, 10f, 10f).intersects(Box(9f, 0f, 20f, 10f)))
    }
}
