package com.rfwalker.core.gnss

import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.Constellation.BEIDOU
import com.rfwalker.core.model.Constellation.GALILEO
import com.rfwalker.core.model.Constellation.GLONASS
import com.rfwalker.core.model.Constellation.GPS
import com.rfwalker.core.model.GnssEngineInfo
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.units.DbHz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GnssMetricsTest {
    private val GT = ThresholdSet.DEFAULTS[ThresholdKey.GNSS_CN0]
    private val L1 = 1575.42e6
    private val L5 = 1176.45e6

    private fun sat(c: Constellation, svid: Int, cn0: Double, used: Boolean = false, hz: Double? = L1) =
        GnssSatReading(svid, c, DbHz(cn0), used, 30f, 120f, carrierFreqHz = hz)

    private fun fix(elapsedNs: Long, acc: Float? = 4.5f) =
        GnssFixReading("gps", 1.0, 2.0, fixTimeMs = 0, fixElapsedNs = elapsedNs, horizontalAccuracyM = acc)

    // ---- bands ----

    @Test fun bandGroupsFromCarrierFrequency() {
        assertEquals(GnssBand.L1, GnssBands.of(L1))
        assertEquals(GnssBand.L1, GnssBands.of(1561.098e6)) // BeiDou B1I
        assertEquals(GnssBand.L1, GnssBands.of(1602.5625e6)) // GLONASS G1, k = 1
        assertEquals(GnssBand.L5, GnssBands.of(L5))
        assertEquals(GnssBand.OTHER, GnssBands.of(1227.6e6)) // GPS L2
        assertEquals(GnssBand.OTHER, GnssBands.of(1207.14e6)) // Galileo E5b
        assertEquals(GnssBand.UNKNOWN, GnssBands.of(null))
        assertEquals("—", GnssBand.UNKNOWN.label)
    }

    @Test fun signalNamesPerConstellation() {
        assertEquals("L1", GnssBands.signalName(GPS, L1))
        assertEquals("L5", GnssBands.signalName(GPS, L5))
        assertEquals("E1", GnssBands.signalName(GALILEO, L1))
        assertEquals("E5a", GnssBands.signalName(GALILEO, L5))
        assertEquals("B1I", GnssBands.signalName(BEIDOU, 1561.098e6))
        assertEquals("B1C", GnssBands.signalName(BEIDOU, L1))
        assertEquals("B2a", GnssBands.signalName(BEIDOU, L5))
        assertEquals("G1", GnssBands.signalName(GLONASS, 1598.0625e6)) // k = -7
        assertEquals("G1", GnssBands.signalName(GLONASS, 1605.375e6)) // k = 6
        assertEquals("G2", GnssBands.signalName(GLONASS, 1246.0e6))
        assertNull(GnssBands.signalName(GPS, null))
        assertNull(GnssBands.signalName(GPS, 1300e6))
    }

    @Test fun constellationFromCodeKeepsUnknownCodes() {
        assertEquals(GPS, Constellation.fromCode(1))
        assertEquals(GALILEO, Constellation.fromCode(6))
        assertEquals(Constellation.IRNSS, Constellation.fromCode(7))
        assertEquals(Constellation.UNKNOWN, Constellation.fromCode(42))
    }

    // ---- quality ----

    @Test fun qualityThresholds() {
        assertEquals(GnssQuality.EXCELLENT, GnssQuality.of(38.0, GT))
        assertEquals(GnssQuality.GOOD, GnssQuality.of(37.9, GT))
        assertEquals(GnssQuality.GOOD, GnssQuality.of(30.0, GT))
        assertEquals(GnssQuality.FAIR, GnssQuality.of(29.9, GT))
        assertEquals(GnssQuality.FAIR, GnssQuality.of(22.0, GT))
        assertEquals(GnssQuality.POOR, GnssQuality.of(21.9, GT))
        assertEquals(GnssQuality.NONE, GnssQuality.of(null, GT))
    }

    @Test fun qualityFollowsThresholds() {
        assertEquals(GnssQuality.GOOD, GnssQuality.of(35.0, GT))
        assertEquals(GnssQuality.EXCELLENT, GnssQuality.of(35.0, Thresholds(34.0, 30.0, 22.0)))
        assertEquals(GnssQuality.NONE, GnssQuality.of(null, Thresholds(34.0, 30.0, 22.0)))
    }

    // ---- summary ----

    @Test fun emptyStatusIsNone() {
        val s = GnssSummary.of(emptyList(), null, 0)
        assertEquals(0, s.satsVisible); assertEquals(0, s.satsUsed); assertNull(s.top4Cn0DbHz); assertNull(s.maxCn0DbHz)
        assertEquals(GnssQuality.NONE, GnssQuality.of(s.top4Cn0DbHz, GT)); assertFalse(s.hasFix)
    }

    @Test fun top4IsMeanOfFourStrongest() {
        val sats = listOf(sat(GPS, 1, 20.0), sat(GPS, 2, 40.0), sat(GPS, 3, 36.0), sat(GPS, 4, 30.0), sat(GPS, 5, 34.0))
        val s = GnssSummary.of(sats, null, 0)
        assertEquals((40.0 + 36 + 34 + 30) / 4, s.top4Cn0DbHz!!, 1e-9)
        assertEquals(4, s.top4Count)
        assertEquals(40.0, s.maxCn0DbHz!!, 1e-9)
        assertEquals(GnssQuality.GOOD, GnssQuality.of(s.top4Cn0DbHz, GT))
    }

    @Test fun fewerThanFourUsesThoseThere() {
        val s = GnssSummary.of(listOf(sat(GPS, 1, 24.0), sat(GPS, 2, 26.0)), null, 0)
        assertEquals(25.0, s.top4Cn0DbHz!!, 1e-9)
        assertEquals(2, s.top4Count)
    }

    @Test fun zeroCn0IsListedButNotVisible() {
        val s = GnssSummary.of(listOf(sat(GPS, 1, 0.0), sat(GPS, 2, 30.0), sat(GLONASS, 3, 0.0)), null, 0)
        assertEquals(3, s.satsListed); assertEquals(1, s.satsVisible)
        assertEquals(ConstellationCount(visible = 0, used = 0, listed = 1), s.perConstellation[GLONASS])
        assertEquals(30.0, s.top4Cn0DbHz!!, 1e-9)
    }

    @Test fun dualFrequencySatelliteCountsOnceWithItsStrongestSignal() {
        val sats = listOf(
            sat(GPS, 1, 30.0, used = true, hz = L1), sat(GPS, 1, 35.0, used = false, hz = L5),
            sat(GALILEO, 1, 25.0, hz = L1), // same SVID, other constellation: a different satellite
        )
        val s = GnssSummary.of(sats, null, 0)
        assertEquals(3, s.signalsListed); assertEquals(2, s.satsListed); assertEquals(2, s.satsVisible)
        assertEquals(1, s.satsUsed)
        assertEquals((35.0 + 25.0) / 2, s.top4Cn0DbHz!!, 1e-9)
        assertEquals(1, s.l5Signals)
        assertEquals(ConstellationCount(visible = 1, used = 1, listed = 1), s.perConstellation[GPS])
    }

    @Test fun fixIsFreshForFiveSeconds() {
        val sats = listOf(sat(GPS, 1, 30.0, used = true))
        val fresh = GnssSummary.of(sats, fix(1_000_000_000L), 6_000_000_000L)
        assertTrue(fresh.hasFix); assertEquals(4.5f, fresh.accuracyM)
        val stale = GnssSummary.of(sats, fix(1_000_000_000L), 6_000_000_001L)
        assertFalse(stale.hasFix); assertNull(stale.accuracyM)
        assertEquals(5_000_000_001L, stale.fixAgeNs)
    }

    // ---- raw dump ----

    @Test fun rawDumpHidesPositionAndListsEverySignal() {
        val items = listOf(
            sat(GPS, 7, 41.0, used = true), sat(GPS, 7, 37.5, hz = L5),
            GnssFixReading("gps", 51.123456, -0.654321, 0, 900, horizontalAccuracyM = 3f),
            GnssEngineInfo(engineRunning = true, ttffMs = 4200, statusCallbacks = 12),
        )
        val text = GnssRawDump.format(0, 1_000, items, demo = false, gnssThresholds = GT)
        assertFalse(text.contains("51.12")); assertFalse(text.contains("0.654"))
        assertTrue(text.contains("position=hidden"))
        assertTrue(text.contains("ttff=4200 ms"))
        assertTrue(text.contains("1575.420")); assertTrue(text.contains("1176.450"))
        assertTrue(text.contains("L5/E5a/B2a"))
    }
}
