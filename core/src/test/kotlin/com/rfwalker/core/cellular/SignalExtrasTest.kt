package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.Plmn
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignalExtrasTest {
    private val U = Int.MAX_VALUE

    @Test fun connectionStatusKeepsNoneToSecondaryAndDropsUnknown() {
        assertEquals(0, SignalExtras.connectionStatus(0))
        assertEquals(1, SignalExtras.connectionStatus(1))
        assertEquals(2, SignalExtras.connectionStatus(2))
        assertNull(SignalExtras.connectionStatus(U)) // CONNECTION_UNKNOWN
        assertNull(SignalExtras.connectionStatus(-1))
    }

    @Test fun levelIsZeroToFourBars() {
        assertEquals(0, SignalExtras.level(0))
        assertEquals(4, SignalExtras.level(4))
        assertNull(SignalExtras.level(5))
        assertNull(SignalExtras.level(-1))
    }

    @Test fun asuUsesThePerRatRangeAndUnknownCode() {
        assertEquals(31, SignalExtras.asu(Rat.GSM, 31))
        assertNull(SignalExtras.asu(Rat.GSM, 99))
        assertNull(SignalExtras.asu(Rat.GSM, 32))
        assertEquals(97, SignalExtras.asu(Rat.LTE, 97))
        assertNull(SignalExtras.asu(Rat.LTE, 99))
        assertEquals(0, SignalExtras.asu(Rat.NR, 0))
        assertNull(SignalExtras.asu(Rat.NR, 99))
        assertEquals(-5, SignalExtras.asu(Rat.UMTS, -5))
        assertEquals(91, SignalExtras.asu(Rat.UMTS, 91))
        assertNull(SignalExtras.asu(Rat.UMTS, 255))
        assertNull(SignalExtras.asu(Rat.LTE, U))
    }

    @Test fun cqiTableIndexRanges() {
        assertEquals(1, SignalExtras.lteCqiTableIndex(1))
        assertEquals(6, SignalExtras.lteCqiTableIndex(6))
        assertNull(SignalExtras.lteCqiTableIndex(0))
        assertNull(SignalExtras.lteCqiTableIndex(7))
        assertNull(SignalExtras.lteCqiTableIndex(U))
        assertEquals(1, SignalExtras.nrCsiCqiTableIndex(1))
        assertEquals(3, SignalExtras.nrCsiCqiTableIndex(3))
        assertNull(SignalExtras.nrCsiCqiTableIndex(4))
        assertNull(SignalExtras.nrCsiCqiTableIndex(U))
    }

    @Test fun csiCqiReportKeepsOnlyZeroToFifteen() {
        assertEquals(listOf(0, 7, 15), SignalExtras.csiCqiReport(listOf(0, 7, 15)))
        assertEquals(listOf(9), SignalExtras.csiCqiReport(listOf(U, 9, 16, -1)))
        assertEquals(emptyList<Int>(), SignalExtras.csiCqiReport(emptyList()))
    }

    @Test fun nrTimingAdvanceIsZeroTo1282Micros() {
        assertEquals(0, SignalExtras.nrTimingAdvanceMicros(0))
        assertEquals(1282, SignalExtras.nrTimingAdvanceMicros(1282))
        assertNull(SignalExtras.nrTimingAdvanceMicros(1283))
        assertNull(SignalExtras.nrTimingAdvanceMicros(U))
    }

    @Test fun signalTimestampZeroOrNegativeIsUnknown() {
        assertEquals(1234L, SignalExtras.timestampMillis(1234L))
        assertNull(SignalExtras.timestampMillis(0L))
        assertNull(SignalExtras.timestampMillis(Long.MAX_VALUE))
    }

    @Test fun nrSignalStrengthIsDerivedFromTheNrLeg() {
        val lte = CellSignal(rsrpDbm = Dbm(-90))
        val nr = CellSignal(rsrpDbm = Dbm(-80))
        fun reading(legs: List<CellSignalLeg>) = SimCellReading(
            subscriptionId = 1, slotIndex = 0, carrier = null, simPlmn = Plmn("602", "01"), isDataSim = true,
            service = null, displayOverride = com.rfwalker.core.model.DisplayOverride.NONE, cells = emptyList(),
            signalLegs = legs, rawSignalStrength = null,
        )
        assertEquals(nr, reading(listOf(CellSignalLeg(Rat.LTE, lte), CellSignalLeg(Rat.NR, nr))).nrSignalStrength)
        assertNull(reading(listOf(CellSignalLeg(Rat.LTE, lte))).nrSignalStrength)
    }
}
