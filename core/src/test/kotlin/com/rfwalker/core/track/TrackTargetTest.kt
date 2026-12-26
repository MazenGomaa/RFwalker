package com.rfwalker.core.track

import com.rfwalker.core.gnss.GnssBand
import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackTargetTest {
    private fun roundTrip(t: TrackTarget) = assertEquals(t, TrackTarget.parse(t.text))

    @Test fun bleRoundTrip() {
        val t = TrackTarget.Ble("AA:BB:CC:00:11:22")
        assertEquals("BLE:AA:BB:CC:00:11:22", t.text)
        assertEquals("dBm", t.unit)
        roundTrip(t)
    }

    @Test fun bleAddressUppercased() {
        assertEquals("BLE:AA:BB:CC:00:11:22", TrackTarget.Ble("aa:bb:cc:00:11:22").text)
        assertEquals(TrackTarget.Ble("AA:BB:CC:00:11:22"), TrackTarget.parse("BLE:aa:bb:cc:00:11:22"))
    }

    @Test fun wifiBssidLowercased() {
        val t = TrackTarget.WifiAp("AA:BB:CC:DD:EE:FF")
        assertEquals("WIFI:AP:aa:bb:cc:dd:ee:ff", t.text)
        assertEquals("dBm", t.unit)
        roundTrip(t)
        assertEquals(t, TrackTarget.WifiAp("aa:bb:cc:dd:ee:ff"))
    }

    @Test fun cellRoundTripAllFields() {
        val t = TrackTarget.Cell(2, Rat.LTE, 123, 1300, 5_123_456L)
        assertEquals("CELL:2:LTE:123:1300:5123456", t.text)
        assertEquals("dBm", t.unit)
        roundTrip(t)
    }

    @Test fun cellRoundTripWithNulls() {
        val t = TrackTarget.Cell(1, Rat.GSM, null, 62, 1234L)
        assertEquals("CELL:1:GSM:_:62:1234", t.text)
        roundTrip(t)
        roundTrip(TrackTarget.Cell(1, Rat.NR, null, null, null))
    }

    @Test fun gnssRoundTrip() {
        val t = TrackTarget.GnssSat(1, 12, GnssBand.L5)
        assertEquals("GNSS:1:12:L5", t.text)
        assertEquals("dB-Hz", t.unit)
        roundTrip(t)
    }

    @Test fun invalidTextsAreNull() {
        listOf(
            "", "BLE:", "WIFI:AP:", "WIFI:x", "CELL:1:LTE:1:2", "CELL:x:LTE:1:2:3", "CELL:1:XYZ:1:2:3",
            "CELL:1:LTE:a:2:3", "GNSS:1:12", "GNSS:1:12:L9", "GNSS:a:12:L1", "FOO:bar",
        ).forEach { assertNull(it, TrackTarget.parse(it)) }
    }
}
