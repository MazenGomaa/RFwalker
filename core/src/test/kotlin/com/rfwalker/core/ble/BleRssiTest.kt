package com.rfwalker.core.ble

import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Build 20b, F20-1: `ScanResult.getRssi()` 127 means "not available" and must never become a reading. */
class BleRssiTest {
    private val s = 1_000_000_000L

    @Test fun sentinelIsNotAValue() {
        assertNull(BleRssi.of(127))
        assertEquals(Dbm(-60), BleRssi.of(-60))
        assertEquals(Dbm(-127), BleRssi.of(-127))
    }

    @Test fun aggregatorCountsAdvertButKeepsLastRealRssi() {
        val agg = BleAggregator()
        agg.tracked = "AA"
        agg.addAdverts(listOf(BleAdvReading("AA", Dbm(-70), 1 * s)))
        agg.addAdverts(listOf(BleAdvReading("AA", null, 2 * s)))
        val d = agg.device("AA", 2 * s)!!
        assertEquals(-70, d.rawRssiDbm)
        assertEquals(-70.0, d.smoothedRssiDbm, 1e-9)
        assertEquals(2L, d.adverts)
        assertEquals(2 * s, d.lastSeenNs)
        assertEquals(1, agg.history(2 * s).size) // the 127 advert is not a graph point
    }

    @Test fun deviceWithOnlySentinelHasNoRssi() {
        val agg = BleAggregator()
        agg.addAdverts(listOf(BleAdvReading("AA", null, 1 * s)))
        val d = agg.device("AA", 1 * s)!!
        assertNull(d.rawRssiDbm)
        assertTrue(d.smoothedRssiDbm.isInfinite())
        assertEquals(1L, d.adverts)
    }

    @Test fun rotatingKinds() {
        assertTrue(BleAddressKind.RESOLVABLE.rotates)
        assertTrue(BleAddressKind.NON_RESOLVABLE.rotates)
        assertFalse(BleAddressKind.PUBLIC.rotates)
        assertFalse(BleAddressKind.RANDOM_STATIC.rotates)
        assertFalse(BleAddressKind.UNKNOWN.rotates)
    }

    @Test fun dumpSaysNotAvailable() {
        val text = BleRows.dump(listOf(BleAdvReading("AA:BB", null, 1 * s)), null)
        assertTrue(text, text.contains("rssi=— (127, not available)"))
    }
}
