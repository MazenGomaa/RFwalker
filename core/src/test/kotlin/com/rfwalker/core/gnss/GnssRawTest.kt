package com.rfwalker.core.gnss

import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssClockReading
import com.rfwalker.core.model.GnssMeasurementReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GnssRawTest {
    private val week = GnssRawMath.WEEK_NS
    private val day = GnssRawMath.DAY_NS

    private fun m(
        c: Constellation, state: Int, svTimeNs: Long, offsetNs: Double = 0.0, prr: Double = 0.0, hz: Double? = 1575.42e6,
    ) = GnssMeasurementReading(
        svid = 5, constellationCode = c.code, timeOffsetNs = offsetNs, state = state, receivedSvTimeNs = svTimeNs,
        receivedSvTimeUncertaintyNs = 10, cn0DbHz = 40.0, pseudorangeRateMps = prr, pseudorangeRateUncertaintyMps = 0.1,
        adrState = 0, adrM = 0.0, adrUncertaintyM = 0.0, multipathIndicator = 0, carrierFreqHz = hz,
    )

    /** Receiver time 10 weeks + 100 s (GPS time), expressed as the platform does: timeNanos - fullBias. */
    private val rxGpsNs = 10 * week + 100_000_000_000L
    private fun clock(leap: Int? = null, fullBias: Long? = -rxGpsNs + 5_000L, bias: Double = 0.0) =
        GnssClockReading(timeNanos = 5_000L, hardwareClockDiscontinuityCount = 0, fullBiasNanos = fullBias, biasNs = bias, leapSecond = leap)

    // ---- labels ----

    @Test fun stateBitsToNames() {
        assertEquals(listOf("code lock", "bit sync", "subframe sync", "TOW decoded"), GnssRawLabels.state(0x0F))
        assertEquals(listOf("TOW known", "2nd code lock"), GnssRawLabels.state(16384 or 65536))
        assertEquals(listOf("unknown"), GnssRawLabels.state(0))
        assertEquals(listOf("code lock", "bit 0x80000"), GnssRawLabels.state(1 or 0x80000))
    }

    @Test fun adrAndMultipathLabels() {
        assertEquals(listOf("valid", "cycle slip"), GnssRawLabels.adrState(1 or 4))
        assertEquals(listOf("none"), GnssRawLabels.adrState(0))
        assertEquals(listOf("half-cycle resolved", "half-cycle reported"), GnssRawLabels.adrState(8 or 16))
        assertEquals("unknown", GnssRawLabels.multipath(0))
        assertEquals("detected", GnssRawLabels.multipath(1))
        assertEquals("not detected", GnssRawLabels.multipath(2))
        assertEquals("code 7", GnssRawLabels.multipath(7))
    }

    @Test fun shortStateSummaryPicksTheHighestTimeLevel() {
        assertEquals("TOW", GnssRawLabels.timeLevel(Constellation.GPS, 1 or 2 or 4 or 8))
        assertEquals("TOW", GnssRawLabels.timeLevel(Constellation.GALILEO, 16384))
        assertEquals("TOD", GnssRawLabels.timeLevel(Constellation.GLONASS, 128))
        assertEquals("subframe", GnssRawLabels.timeLevel(Constellation.GPS, 1 or 2 or 4))
        assertEquals("bit", GnssRawLabels.timeLevel(Constellation.GPS, 1 or 2))
        assertEquals("code", GnssRawLabels.timeLevel(Constellation.GPS, 1))
        assertEquals("—", GnssRawLabels.timeLevel(Constellation.GPS, 0))
    }

    // ---- Doppler ----

    @Test fun dopplerFromPseudorangeRate() {
        // -PRR * f / c: approaching satellite (negative PRR) gives a positive Doppler.
        val hz = GnssRawMath.dopplerHz(m(Constellation.GPS, 8, 0, prr = -299.792458))!!
        assertEquals(1575.42, hz, 1e-6)
        assertNull(GnssRawMath.dopplerHz(m(Constellation.GPS, 8, 0, prr = 10.0, hz = null)))
    }

    // ---- pseudorange ----

    @Test fun gpsPseudorangeFromTowDecoded() {
        // Signal sent 70 ms before reception: 0.07 s * c.
        val sv = 100_000_000_000L - 70_000_000L
        val pr = GnssRawMath.pseudorangeM(m(Constellation.GPS, 8, sv), clock())!!
        assertEquals(0.07 * GnssRawMath.C_MPS, pr, 1e-3)
    }

    @Test fun pseudorangeUsesTimeOffsetAndBias() {
        val sv = 100_000_000_000L - 70_000_000L
        val pr = GnssRawMath.pseudorangeM(m(Constellation.GPS, 8, sv, offsetNs = 1_000.0), clock(bias = 500.0))!!
        assertEquals((0.07 + 0.0000005) * GnssRawMath.C_MPS, pr, 1e-3)
    }

    @Test fun gpsWithoutTowGivesNull() {
        assertNull(GnssRawMath.pseudorangeM(m(Constellation.GPS, 1 or 2 or 4, 1L), clock()))
        assertNull(GnssRawMath.pseudorangeM(m(Constellation.GPS, 8, 1L), clock(fullBias = null)))
    }

    @Test fun weekRolloverIsHandled() {
        // Receiver just after the week start, satellite time just before the end of the previous week.
        val rx = 11 * week + 10_000_000L
        val c = GnssClockReading(timeNanos = 0, hardwareClockDiscontinuityCount = 0, fullBiasNanos = -rx, biasNs = 0.0)
        val sv = week - 60_000_000L
        assertEquals(0.07 * GnssRawMath.C_MPS, GnssRawMath.pseudorangeM(m(Constellation.GPS, 8, sv), c)!!, 1e-3)
    }

    @Test fun beidouIsFourteenSecondsBehindGps() {
        val sv = 100_000_000_000L - 14_000_000_000L - 70_000_000L
        val pr = GnssRawMath.pseudorangeM(m(Constellation.BEIDOU, 8, sv), clock())!!
        assertEquals(0.07 * GnssRawMath.C_MPS, pr, 1e-3)
    }

    @Test fun glonassUsesTimeOfDayPlusThreeHoursMinusLeapSeconds() {
        val rxGlo = (rxGpsNs + 3 * 3_600_000_000_000L - 18_000_000_000L).mod(day)
        val sv = rxGlo - 70_000_000L
        val pr = GnssRawMath.pseudorangeM(m(Constellation.GLONASS, 128, sv, hz = 1602e6), clock(leap = 18))!!
        assertEquals(0.07 * GnssRawMath.C_MPS, pr, 1e-3)
        // Without the chip's leap second the current value (18 s) is used and the result says so.
        assertEquals(18, GnssRawMath.leapSecondsUsed(clock()))
        assertEquals(0.07 * GnssRawMath.C_MPS, GnssRawMath.pseudorangeM(m(Constellation.GLONASS, 128, sv), clock())!!, 1e-3)
    }

    // ---- rows ----

    @Test fun signalLabelJoinsBandAndCode() {
        assertEquals("L5 Q", GnssRawRows.signalLabel(m(Constellation.GPS, 8, 0, hz = 1176.45e6).copy(codeType = "Q")))
        assertEquals("L1", GnssRawRows.signalLabel(m(Constellation.GPS, 8, 0)))
        assertEquals("1300 MHz", GnssRawRows.signalLabel(m(Constellation.GPS, 8, 0, hz = 1300e6)))
        assertEquals("—", GnssRawRows.signalLabel(m(Constellation.GPS, 8, 0, hz = null)))
    }

    @Test fun rowsHideAdrUnlessValidAndMarkDerived() {
        val rows = GnssRawRows.measurementRows(m(Constellation.GPS, 8, 100_000_000_000L - 70_000_000L), clock()).toMap()
        assertNull(rows["Accumulated delta range"])
        assertEquals("20985.472 km", rows["Pseudorange (derived)"])
        val valid = m(Constellation.GPS, 8, 0).copy(adrState = 1, adrM = 12.5)
        assertEquals("12.500 m", GnssRawRows.measurementRows(valid, clock()).toMap()["Accumulated delta range"])
    }

    @Test fun capabilityValues() {
        assertEquals("yes", GnssRawRows.capabilityValue(true, 31))
        assertEquals("no", GnssRawRows.capabilityValue(false, 31))
        assertEquals("unknown", GnssRawRows.capabilityValue(null, 34, code = 0))
        assertEquals("— (needs Android API 34)", GnssRawRows.capabilityValue(null, 34))
    }

    @Test fun sbasAndImplausibleValuesGiveNull() {
        assertNull(GnssRawMath.pseudorangeM(m(Constellation.SBAS, 8, 1L), clock()))
        // Satellite time after reception by 1 s: negative range, rejected.
        val sv = 101_000_000_000L
        assertNull(GnssRawMath.pseudorangeM(m(Constellation.GPS, 8, sv), clock()))
    }
}
