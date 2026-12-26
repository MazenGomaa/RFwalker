package com.rfwalker.app.recording

import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.ManufacturerData
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.units.DbHz
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowMappingTest {
    private val sid = 42L
    private fun <T : com.rfwalker.core.source.Reading> batch(items: List<T>) = ReadingBatch(7_000L, 1_700_000_000_000L, items)

    private fun lte(pci: Int, rsrp: Int) = CellObservation(
        CellIdentity(Rat.LTE, "602", "01", 1, 77L, pci, 1300), CellSignal(rsrpDbm = Dbm(rsrp)), true, 6_000L, "CellInfoLte:{}",
        connectionStatus = 1,
    )

    private fun second(vararg sims: SimCellReading) = RowMapping.cellularSecond(sid, 7_000L, 1_700_000_000_000L, sims.toList())

    @Test fun noServiceSimGivesSampleButNoReading() {
        val r = SimCellReading(3, 0, "we", null, false, ServiceInfo(false, false, null), DisplayOverride.NONE, emptyList(), emptyList(), null)
        val rows = second(r)
        assertTrue(rows.readings.isEmpty())
        assertTrue(rows.cellSnapshots.isEmpty())
        val s = rows.cellSamples.single()
        assertEquals(0, s.simSlot); assertNull(s.rat); assertEquals(sid, s.sessionId)
        assertEquals(7_000L, s.elapsedNs); assertEquals(1_700_000_000_000L, s.wallMs); assertNull(s.measuredElapsedNs)
    }

    @Test fun unknownServiceGivesNoSample() {
        // Start-up: the source published before the SIM's service state or cells arrived. Unknown is not "no service".
        val r = SimCellReading(3, 0, "we", null, false, null, DisplayOverride.NONE, emptyList(), emptyList(), null)
        assertTrue(second(r).cellSamples.isEmpty())
        val inServiceNoCellsYet = r.copy(service = ServiceInfo(true, false, "we"))
        assertTrue(second(inServiceNoCellsYet).cellSamples.isEmpty())
    }

    private fun nsa() = SimCellReading(
        2, 1, "Vodafone", null, true, ServiceInfo(true, false, "Vodafone"), DisplayOverride.NR_NSA, listOf(lte(33, -90)),
        listOf(CellSignalLeg(Rat.NR, CellSignal(rsrpDbm = Dbm(-100)))), null,
    )

    @Test fun nsaWritesNrAndLteAnchorRowsAtTheTickTime() {
        val rows = second(nsa())
        val metrics = rows.readings.map { it.metric }.toSet()
        assertTrue(metrics.toString(), "NR.SS_RSRP" in metrics && "LTE.RSRP" in metrics)
        assertTrue(rows.readings.all { it.targetKey == "CELL:SIM2" && it.simSlot == 1 && it.source == "CELLULAR" })
        assertTrue(rows.readings.all { it.elapsedNs == 7_000L && it.wallMs == 1_700_000_000_000L })
        assertEquals("NR", rows.readings.first { it.metric == "NR.SS_RSRP" }.rat)
        assertEquals(6_000L, rows.readings.first { it.metric == "LTE.RSRP" }.measuredElapsedNs)
        assertTrue(rows.cellSnapshots.isEmpty()) // snapshots are written separately, only when the cells are new
        val sample = rows.cellSamples.single()
        assertEquals("NR", sample.rat); assertEquals(33, sample.pci); assertEquals(1, sample.simSlot)
        assertEquals(6_000L, sample.measuredElapsedNs)
    }

    @Test fun staleInServiceSimGivesNoRows() {
        // Measured at 6 000 ns; 10 s later plus 1 ns it is too old to repeat.
        val rows = RowMapping.cellularSecond(sid, 6_000L + 10_000_000_001L, 1L, listOf(nsa()))
        assertTrue(rows.isEmpty())
    }

    @Test fun eSimSlotIsIgnored() {
        assertTrue(second(nsa().copy(slotIndex = -1)).isEmpty())
    }

    @Test fun snapshotsOfEveryCell() {
        val snaps = RowMapping.cellSnapshots(sid, batch(listOf(nsa())), listOf(nsa()))
        val snap = snaps.single()
        assertEquals("LTE", snap.rat); assertEquals(33, snap.pci); assertEquals(6_000L, snap.measuredElapsedNs)
        assertEquals(1, snap.simSlot); assertEquals(7_000L, snap.elapsedNs)
        assertTrue(snap.rawJson, snap.rawJson.contains("CellInfoLte"))
    }

    @Test fun bleOneRowPerAddressWithAdvertCount() {
        fun adv(a: String, rssi: Int, t: Long) = BleAdvReading(a, Dbm(rssi), t, manufacturerData = listOf(ManufacturerData(76, ByteArray(2))))
        val rows = RowMapping.ble(sid, batch(listOf(adv("AA", -70, 1), adv("AA", -60, 3), adv("BB", -80, 2), adv("AA", -65, 2))), emptySet())
        assertEquals(2, rows.bleSeen.size)
        val a = rows.bleSeen.single { it.address == "AA" }
        assertEquals(3, a.advertsInSecond); assertEquals(-60, a.rssiDbm); assertEquals(3L, a.measuredElapsedNs)
        assertEquals(76, a.companyId)
        assertTrue(rows.readings.isEmpty()) // no starred targets
    }

    @Test fun bleAdvertsWithoutRssiAreNotStoredAsValues() {
        // Build 20b, F20-1: RSSI 127 ("not available") arrives as null. The row takes the newest real RSSI but still
        // counts every advert; an address with no real RSSI in the second gets no row (the column is not nullable).
        val rows = RowMapping.ble(
            sid,
            batch(listOf(BleAdvReading("AA", Dbm(-70), 1), BleAdvReading("AA", null, 3), BleAdvReading("BB", null, 2))),
            setOf("AA", "BB"),
        )
        val a = rows.bleSeen.single()
        assertEquals("AA", a.address); assertEquals(-70, a.rssiDbm); assertEquals(1L, a.measuredElapsedNs)
        assertEquals(2, a.advertsInSecond)
        assertEquals(listOf(-70.0), rows.readings.map { it.value })
    }

    @Test fun gnssFixOnlyWhenSettingOn() {
        val items = listOf(
            GnssSatReading(5, Constellation.GPS, DbHz(30.0), true, 40f, 90f),
            GnssFixReading("gps", 30.0, 31.0, 1L, 6_500L, horizontalAccuracyM = 4f),
        )
        val off = RowMapping.gnss(sid, batch(items), storePosition = false)
        assertTrue(off.gnssFixes.isEmpty())
        assertEquals(1, off.gnssSats.size)
        assertEquals(Constellation.GPS.code, off.gnssSats[0].constellationCode)
        val on = RowMapping.gnss(sid, batch(items), storePosition = true)
        assertEquals(30.0, on.gnssFixes.single().latitudeDeg, 0.0)
        assertEquals(6_500L, on.gnssFixes.single().fixElapsedNs)
        assertTrue(on.readings.any { it.metric == "GNSS.USED" })
    }

    @Test fun wifiApMeasuredTimeFromScanTimestamp() {
        val items = listOf(
            WifiApReading("Home", "aa:bb", Dbm(-60), Mhz(2412.0), scanTimestampUs = 5_000L),
            WifiLinkReading("Home", "aa:bb", Dbm(-55), Mhz(2412.0)),
        )
        val rows = RowMapping.wifi(sid, batch(items), setOf("Home"))
        val ap = rows.wifiAps.single()
        assertEquals(5_000_000L, ap.measuredElapsedNs); assertEquals(2412, ap.freqMhz); assertEquals(-60, ap.rssiDbm)
        assertEquals(setOf("WIFI:CONNECTED", "WIFI:SSID:Home"), rows.readings.map { it.targetKey }.toSet())
    }
}
