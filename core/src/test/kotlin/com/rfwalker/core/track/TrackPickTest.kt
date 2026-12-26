package com.rfwalker.core.track

import com.rfwalker.core.gnss.GnssBand
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.units.DbHz
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val S = 1_000_000_000L
private const val BSSID = "aa:bb:cc:dd:ee:ff"

private fun ap(rssi: Int, ts: Long? = 7_000_000L, bssid: String = BSSID) =
    WifiApReading("Home-5G", bssid, Dbm(rssi), Mhz(5180.0), scanTimestampUs = ts)

private fun cell(
    rat: Rat, pci: Int?, channel: Int?, cellId: Long? = null, registered: Boolean = false,
    signal: CellSignal = CellSignal(rsrpDbm = Dbm(-95)), measured: Long? = 5 * S,
) = CellObservation(CellIdentity(rat, null, null, null, cellId, pci, channel), signal, registered, measured, "")

private fun sim(slot: Int, vararg cells: CellObservation) =
    SimCellReading(slot + 10, slot, "op", null, false, null, DisplayOverride.NONE, cells.toList(), emptyList(), null)

private fun sat(svid: Int, freqHz: Double?, cn0: Double?, el: Float? = 45f) =
    GnssSatReading(svid, Constellation.GPS, cn0?.let { DbHz(it) }, true, el, 100f, carrierFreqHz = freqHz)

class TrackPickTest {
    private val wifiT = TrackTarget.WifiAp(BSSID)

    @Test fun wifiConnectedWins() {
        val link = WifiLinkReading("Home-5G", "AA:BB:CC:DD:EE:FF", Dbm(-50), Mhz(5180.0))
        val v = TrackPick.wifi(wifiT, listOf(ap(-70), link), 9 * S)!!
        assertEquals(-50.0, v.raw, 0.0)
        assertEquals(9 * S, v.measuredNs)
        assertTrue(v.label, v.label.contains("connected"))
        assertTrue(v.label, v.label.contains("ch 36"))
    }

    @Test fun wifiScanFallback() {
        val link = WifiLinkReading("Other", "11:22:33:44:55:66", Dbm(-40), Mhz(2412.0))
        val v = TrackPick.wifi(wifiT, listOf(link, ap(-70, ts = 7_000_000L)), 9 * S)!!
        assertEquals(-70.0, v.raw, 0.0)
        assertEquals(7 * S, v.measuredNs) // scanTimestampUs 7 000 000 µs → 7 s
        assertTrue(!v.label.contains("connected"))
    }

    @Test fun wifiScanWithoutTimestampUsesBatchTime() {
        assertEquals(9 * S, TrackPick.wifi(wifiT, listOf(ap(-70, ts = null)), 9 * S)!!.measuredNs)
    }

    @Test fun wifiAbsentNull() {
        assertNull(TrackPick.wifi(wifiT, listOf(ap(-70, bssid = "00:00:00:00:00:01")), 9 * S))
    }

    @Test fun cellServingByPci() {
        val t = TrackTarget.Cell(1, Rat.LTE, 123, 1300, null)
        val r = sim(0, cell(Rat.LTE, 123, 1300, 999L, registered = true), cell(Rat.LTE, 7, 1300))
        val v = TrackPick.cell(t, listOf(r))!!
        assertEquals(-95.0, v.raw, 0.0)
        assertEquals(5 * S, v.measuredNs)
        assertEquals("LTE PCI 123 · EARFCN 1300 · serving", v.label)
    }

    @Test fun cellCaSecondaryLabelledAsSecondaryServing() {
        val t = TrackTarget.Cell(1, Rat.LTE, 245, 300, null)
        val o = cell(Rat.LTE, 245, 300).copy(connectionStatus = com.rfwalker.core.cellular.SignalExtras.CONNECTION_SECONDARY)
        assertEquals("LTE PCI 245 · EARFCN 300 · secondary serving (CA)", TrackPick.cell(t, listOf(sim(0, o)))!!.label)
    }

    @Test fun cellSamePciOtherChannelNotMatched() {
        val t = TrackTarget.Cell(1, Rat.LTE, 123, 1300, null)
        assertNull(TrackPick.cell(t, listOf(sim(0, cell(Rat.LTE, 123, 6300)))))
    }

    @Test fun gsmMatchedByCellId() {
        val t = TrackTarget.Cell(1, Rat.GSM, null, 62, 1234L)
        val g = CellSignal(rssiDbm = Dbm(-80))
        val r = sim(0, cell(Rat.GSM, null, 62, 4321L, signal = CellSignal(rssiDbm = Dbm(-60))), cell(Rat.GSM, null, 62, 1234L, signal = g))
        assertEquals(-80.0, TrackPick.cell(t, listOf(r))!!.raw, 0.0)
    }

    @Test fun cellImplausibleNull() {
        val t = TrackTarget.Cell(1, Rat.UMTS, 300, 10700, null)
        val r = sim(0, cell(Rat.UMTS, 300, 10700, signal = CellSignal(rscpDbm = Dbm(-24))))
        assertNull(TrackPick.cell(t, listOf(r)))
    }

    @Test fun cellWithoutMeasuredTimeNull() {
        val t = TrackTarget.Cell(1, Rat.LTE, 123, 1300, null)
        assertNull(TrackPick.cell(t, listOf(sim(0, cell(Rat.LTE, 123, 1300, measured = null)))))
    }

    @Test fun cellOtherSimNotMatched() {
        val t = TrackTarget.Cell(2, Rat.LTE, 123, 1300, null)
        assertNull(TrackPick.cell(t, listOf(sim(0, cell(Rat.LTE, 123, 1300)))))
        assertEquals(-95.0, TrackPick.cell(t, listOf(sim(0), sim(1, cell(Rat.LTE, 123, 1300))))!!.raw, 0.0)
    }

    @Test fun cellFactoryKeepsCellIdOnlyWithoutPci() {
        assertEquals(TrackTarget.Cell(1, Rat.LTE, 123, 1300, null), TrackTarget.Cell.of(1, cell(Rat.LTE, 123, 1300, 999L)))
        assertEquals(TrackTarget.Cell(2, Rat.GSM, null, 62, 1234L), TrackTarget.Cell.of(2, cell(Rat.GSM, null, 62, 1234L)))
    }

    @Test fun cellWithoutPciOrCellIdCannotBeTracked() {
        assertTrue(TrackTarget.Cell.canTrack(cell(Rat.LTE, 1, 100).identity))
        assertTrue(TrackTarget.Cell.canTrack(cell(Rat.GSM, null, 62, 1234L).identity))
        assertTrue(!TrackTarget.Cell.canTrack(cell(Rat.GSM, null, 62, null).identity))
        assertEquals(TrackTarget.Cell(1, Rat.LTE, 1, 100, null), TrackTarget.Cell.of(1, cell(Rat.LTE, 1, 100, 77L).identity))
    }

    @Test fun gnssL1vsL5Separate() {
        val items = listOf(sat(12, 1575.42e6, 40.0), sat(12, 1176.45e6, 33.0))
        val l1 = TrackPick.gnss(TrackTarget.GnssSat(1, 12, GnssBand.L1), items, 3 * S)!!
        val l5 = TrackPick.gnss(TrackTarget.GnssSat(1, 12, GnssBand.L5), items, 3 * S)!!
        assertEquals(40.0, l1.raw, 0.0)
        assertEquals(33.0, l5.raw, 0.0)
        assertEquals(3 * S, l1.measuredNs)
        assertEquals("GPS 12 L1 · el 45°", l1.label)
        assertEquals(TrackTarget.GnssSat(1, 12, GnssBand.L5), TrackTarget.GnssSat.of(items[1]))
    }

    @Test fun gnssNullCn0Null() {
        assertNull(TrackPick.gnss(TrackTarget.GnssSat(1, 12, GnssBand.L1), listOf(sat(12, 1575.42e6, null)), 3 * S))
    }

    @Test fun bleCaseInsensitive() {
        val a = BleAdvReading("aa:bb:cc:dd:ee:ff", Dbm(-60), 4 * S, name = "Tag")
        val b = BleAdvReading("AA:BB:CC:DD:EE:FF", Dbm(-55), 5 * S, name = "Tag")
        val v = TrackPick.ble(TrackTarget.Ble("AA:BB:CC:DD:EE:FF"), listOf(b, a))!!
        assertEquals(-55.0, v.raw, 0.0) // newest by timestamp
        assertEquals(5 * S, v.measuredNs)
        assertEquals("Tag", v.label)
    }
}
