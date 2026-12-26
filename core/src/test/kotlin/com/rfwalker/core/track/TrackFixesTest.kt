package com.rfwalker.core.track

import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.ManufacturerData
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Build 20b fixes on the Track screen logic (F20-1, F20-2, F20-4, F20-5). */
class TrackFixesTest {
    private val s = 1_000_000_000L
    private val addr = "4A:00:00:00:00:01"
    private val t = TrackTarget.Ble(addr)

    @Test fun bleSkipsAdvertsWithoutRssi() {
        val a = BleAdvReading(addr, Dbm(-62), 1 * s)
        val b = BleAdvReading(addr, null, 2 * s)
        val v = TrackPick.ble(t, listOf(a, b))!!
        assertEquals(-62.0, v.raw, 0.0)
        assertEquals(1 * s, v.measuredNs)
        assertNull(TrackPick.ble(t, listOf(b)))
    }

    @Test fun bleNamelessUsesDerivedLabelAndAddressBelow() {
        // Microsoft beacon, scenario 0x01 = Windows device (BleIdentify).
        val cdp = BleAdvReading(addr, Dbm(-50), 1 * s, manufacturerData = listOf(ManufacturerData(0x0006, byteArrayOf(0x01, 0x09, 0x20, 0x02))))
        val v = TrackPick.ble(t, listOf(cdp))!!
        assertEquals("Windows device", v.label)
        assertEquals(addr, v.detail)
        val named = TrackPick.ble(t, listOf(BleAdvReading(addr, Dbm(-50), 1 * s, name = "Buds")))!!
        assertEquals("Buds", named.label)
        assertEquals(addr, named.detail)
        val unknown = TrackPick.ble(t, listOf(BleAdvReading(addr, Dbm(-50), 1 * s)))!!
        assertEquals(addr, unknown.label)
    }

    @Test fun rangeGrowsToTheDataInTens() {
        val base = -100.0..-30.0
        assertEquals(base, TrackRange.fit(base, emptyList()))
        assertEquals(base, TrackRange.fit(base, listOf(-34.0, -90.0)))
        assertEquals(-100.0..-20.0, TrackRange.fit(base, listOf(-27.0)))
        assertEquals(-110.0..-30.0, TrackRange.fit(base, listOf(-104.0)))
    }

    @Test fun wifiScanStaleWaitsForTheNextAllowedScan() {
        // Burst of 4 scans 3 s apart, then throttled: next scan 100 s after the last one.
        val measured = 50 * s
        assertEquals(10 * s, TrackStale.wifiScanNs(scanGapNs = 3 * s, measuredNs = measured, nextAllowedNs = null))
        assertEquals(110 * s, TrackStale.wifiScanNs(scanGapNs = 3 * s, measuredNs = measured, nextAllowedNs = 150 * s))
        // Gap rule wins when it is longer.
        assertEquals(60 * s, TrackStale.wifiScanNs(scanGapNs = 30 * s, measuredNs = measured, nextAllowedNs = 52 * s))
    }
}
