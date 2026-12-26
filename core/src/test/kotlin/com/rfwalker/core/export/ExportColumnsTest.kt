package com.rfwalker.core.export

import com.rfwalker.core.wifi.OuiTable
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportColumnsTest {
    private val session = ExportSession(
        1, "Log, \"A\"", "", "LOG", 1_764_000_000_000L, 1_000_000_000L, null, null, null, false, "", "SM", "17",
        null, null, "{}", null,
    )
    private val ctx = ExportContext(mapOf(1L to session), ZoneId.of("UTC"), OuiTable.parse("001122\tAcme"))

    private fun reading(elapsed: Long = 3_500_000_000, measured: Long? = 3_000_000_000) =
        ReadingRow(1, 1, elapsed, measured, 1_764_000_002_500L, "cellular", 0, "LTE", "k", "rsrp", -97.0, "dBm")
    private fun cell(rat: String = "LTE", channel: Int? = 1300, bw: Int? = 20000) =
        CellSnapshotRow(1, 1, 5, null, 1_764_000_000_000L, 0, true, rat, "602", "04", 100, 7L, 12, channel, bw, "{}")
    private fun wifi(freq: Int = 5180, cap: String = "[RSN-SAE-CCMP][ESS]", std: Int = 6, bssid: String = "02:11:22:33:44:55") =
        WifiApRow(1, 1, 5, null, 0, bssid, "x", freq, 0, 0, 2, std, cap, -50)
    private fun sat(code: Int = 6, hz: Double? = 1.17645e9) =
        GnssSatRow(1, 1, 5, 0, code, 3, 30.0, true, 1f, 2f, hz)

    private fun cellsOf(row: ExportRow) = ExportColumns.cells(row, ctx)
    private fun h(t: ExportTable) = ExportColumns.header(t)

    private val sampleRows: Map<ExportTable, ExportRow> = mapOf(
        ExportTable.READINGS to reading(),
        ExportTable.CELL_SAMPLES to CellSampleRow(1, 1, 5, 0, 0, "LTE", 1, 1300, 2L, null),
        ExportTable.CELLS to cell(),
        ExportTable.WIFI to wifi(),
        ExportTable.BLE to BleSeenRow(1, 1, 5, null, 0, "AA:BB", "n", -60, null, 0x4C, 3),
        ExportTable.GNSS to sat(),
        ExportTable.GNSS_FIXES to GnssFixRow(1, 1, 5, 0, 4, 30.0, 31.0, 5f),
        ExportTable.EVENTS to EventRow(1, 1, 5, 0, "handover", "{}"),
        ExportTable.MARKERS to MarkerRow(1, 1, 1, 5, 0, "note"),
        ExportTable.STATS to StatRow(1, 1, "k", "rsrp", "dBm", 3, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, null),
    )

    @Test fun everyTableCellCountMatchesHeader() {
        sampleRows.forEach { (t, row) -> assertEquals(t.name, h(t).size, cellsOf(row).size) }
    }

    @Test fun headersExact() {
        val c = listOf("session_id", "session_name", "wall_iso", "t_rel_s", "elapsed_ns")
        val m = listOf("measured_elapsed_ns", "measured_t_rel_s")
        assertEquals(
            c + m + listOf(
                "bssid", "ssid", "ssid_hex", "freq_mhz", "center0_mhz", "center1_mhz", "channel_width_code", "standard_code",
                "capabilities", "rssi_dbm", "band_derived", "channel_derived", "width_mhz_derived",
                "standard_derived", "security_derived", "vendor_derived", "ssid_hidden_derived",
            ),
            h(ExportTable.WIFI),
        )
        assertEquals(
            c + m + listOf(
                "sim_slot", "registered", "rat", "mcc", "mnc", "area", "cell_id", "pci", "channel", "bandwidth_khz",
                "band_derived", "dl_freq_mhz_derived", "bandwidth_mhz_derived",
            ),
            h(ExportTable.CELLS),
        )
        assertEquals(
            c + listOf(
                "constellation_code", "svid", "cn0_dbhz", "used_in_fix", "elevation_deg", "azimuth_deg", "carrier_hz",
                "constellation_derived", "band_derived", "signal_derived",
            ),
            h(ExportTable.GNSS),
        )
        assertEquals("extra_json", h(ExportTable.STATS).last())
        assertEquals(14, h(ExportTable.STATS).size)
        assertEquals("unit", h(ExportTable.READINGS).last())
        assertEquals("accuracy_m", h(ExportTable.GNSS_FIXES).last())
        assertEquals("company_derived", h(ExportTable.BLE).last())
    }

    @Test fun relativeTimes() {
        val c = cellsOf(reading())
        assertEquals("Log, \"A\"", c[1])
        assertEquals("2025-11-24T16:00:02.500Z", c[2])
        assertEquals(Csv.Fixed("2.500"), c[3])
        assertEquals(3_500_000_000L, c[4])
        assertEquals(3_000_000_000L, c[5])
        assertEquals(Csv.Fixed("2.000"), c[6])
        val n = cellsOf(reading(measured = null))
        assertNull(n[5]); assertNull(n[6])
    }

    @Test fun lteCellDerived() {
        val c = cellsOf(cell())
        val cols = h(ExportTable.CELLS)
        assertEquals("B3", c[cols.indexOf("band_derived")])
        assertEquals(1815.0, c[cols.indexOf("dl_freq_mhz_derived")])
        assertEquals(20.0, c[cols.indexOf("bandwidth_mhz_derived")])
    }

    @Test fun noServiceSampleHasEmptyDerived() {
        val c = cellsOf(CellSampleRow(1, 1, 5, 0, 0, null, null, null, null, null))
        val cols = h(ExportTable.CELL_SAMPLES)
        assertNull(c[cols.indexOf("band_derived")])
        assertNull(c[cols.indexOf("dl_freq_mhz_derived")])
    }

    @Test fun wifiDerived() {
        val cols = h(ExportTable.WIFI)
        val c = cellsOf(wifi())
        assertEquals("5 GHz", c[cols.indexOf("band_derived")])
        assertEquals(36, c[cols.indexOf("channel_derived")])
        assertEquals(80, c[cols.indexOf("width_mhz_derived")])
        assertEquals("Wi-Fi 6 (ax)", c[cols.indexOf("standard_derived")])
        assertEquals("WPA3", c[cols.indexOf("security_derived")])
        assertEquals("randomized", c[cols.indexOf("vendor_derived")])
        val k = cellsOf(wifi(bssid = "00:11:22:33:44:55", std = 0, cap = ""))
        assertNull(k[cols.indexOf("standard_derived")])
        assertNull(k[cols.indexOf("security_derived")])
        assertEquals("Acme", k[cols.indexOf("vendor_derived")])
    }

    @Test fun wifiHiddenNames() {
        val cols = h(ExportTable.WIFI)
        fun ssidCells(ssid: String?) = cellsOf(wifi().copy(ssid = ssid)).let { c ->
            listOf(c[cols.indexOf("ssid")], c[cols.indexOf("ssid_hex")], c[cols.indexOf("ssid_hidden_derived")])
        }
        assertEquals(listOf("x", "78", false), ssidCells("x"))
        assertEquals(listOf("""\x00""", "00", true), ssidCells("\u0000"))
        assertEquals(listOf("", "", true), ssidCells(""))
        assertEquals(listOf(null, null, true), ssidCells(null))
    }

    @Test fun bleCompany() {
        val cols = h(ExportTable.BLE)
        val a = cellsOf(BleSeenRow(1, 1, 5, null, 0, "AA", null, -60, null, 0x4C, 1))
        assertTrue((a[cols.indexOf("company_derived")] as String).isNotEmpty())
        val b = cellsOf(BleSeenRow(1, 1, 5, null, 0, "AA", null, -60, null, null, 1))
        assertNull(b[cols.indexOf("company_derived")])
    }

    @Test fun gnssDerived() {
        val cols = h(ExportTable.GNSS)
        val c = cellsOf(sat())
        assertEquals("Galileo", c[cols.indexOf("constellation_derived")])
        assertEquals("L5/E5a/B2a", c[cols.indexOf("band_derived")])
        assertEquals("E5a", c[cols.indexOf("signal_derived")])
        val n = cellsOf(sat(hz = null))
        assertNull(n[cols.indexOf("band_derived")])
        assertNull(n[cols.indexOf("signal_derived")])
        assertNotNull(c)
    }

    @Test fun rawJsonLine() {
        val row = cell().copy(elapsedNs = 5, rawJson = "{\"a\":1}", simSlot = 0)
        assertEquals("{\"session_id\":1,\"elapsed_ns\":5,\"sim_slot\":0,\"raw\":{\"a\":1}}", ExportColumns.rawJsonLine(row))
        val odd = row.copy(rawJson = "not json")
        assertEquals("{\"session_id\":1,\"elapsed_ns\":5,\"sim_slot\":0,\"raw\":\"not json\"}", ExportColumns.rawJsonLine(odd))
        val trailing = row.copy(rawJson = "{\"a\":1}\n")
        assertEquals("{\"session_id\":1,\"elapsed_ns\":5,\"sim_slot\":0,\"raw\":{\"a\":1}}", ExportColumns.rawJsonLine(trailing))
        val multi = ExportColumns.rawJsonLine(row.copy(rawJson = "{\"a\":\n1}"))
        assertFalse('\n' in multi)
    }
}
