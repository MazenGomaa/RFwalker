package com.rfwalker.core.survey

import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BleScanInfo
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.GnssEngineInfo
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkLost
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.units.Db
import com.rfwalker.core.units.DbHz
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryRowsTest {
    private fun cell(rat: Rat, signal: CellSignal, registered: Boolean = true, measured: Long? = 1_000L, pci: Int? = 10) =
        CellObservation(CellIdentity(rat, "602", "01", 1, 100L, pci, 1300), signal, registered, measured, "raw")

    private fun sim(
        cells: List<CellObservation>,
        slot: Int = 0,
        legs: List<CellSignalLeg> = emptyList(),
        override: DisplayOverride = DisplayOverride.NONE,
    ) = SimCellReading(3, slot, "we", null, false, null, override, cells, legs, null)

    private fun Map<SurveyMetric, Double>.check(m: SurveyMetric, v: Double) = assertEquals(v, getValue(m), 1e-9)
    private fun List<SummaryRow>.byMetric() = associate { it.metric to it.value }

    @Test fun lteHeadlineGivesRsrpRsrqSinr() {
        val rows = SummaryRows.cellular(sim(listOf(cell(Rat.LTE, CellSignal(rsrpDbm = Dbm(-95), rsrqDb = Db(-11.0), sinrDb = Db(8.0))))))
        assertEquals(3, rows.size)
        assertTrue(rows.all { it.target == TargetKey.CellSim(1) && it.simSlot == 0 && it.measuredElapsedNs == 1_000L })
        val m = rows.byMetric()
        m.check(SurveyMetric.LTE_RSRP, -95.0); m.check(SurveyMetric.LTE_RSRQ, -11.0); m.check(SurveyMetric.LTE_SINR, 8.0)
    }

    @Test fun nsaGivesNrAndLteAnchor() {
        val r = sim(
            cells = listOf(cell(Rat.LTE, CellSignal(rsrpDbm = Dbm(-90)), measured = 2_000L)),
            legs = listOf(CellSignalLeg(Rat.LTE, CellSignal(rsrpDbm = Dbm(-90))), CellSignalLeg(Rat.NR, CellSignal(rsrpDbm = Dbm(-100)))),
            override = DisplayOverride.NR_NSA,
            slot = 1,
        )
        val rows = SummaryRows.cellular(r)
        val m = rows.byMetric()
        m.check(SurveyMetric.NR_SS_RSRP, -100.0); m.check(SurveyMetric.LTE_RSRP, -90.0)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.target == TargetKey.CellSim(2) && it.simSlot == 1 })
        assertEquals(null, rows.first { it.metric == SurveyMetric.NR_SS_RSRP }.measuredElapsedNs)
        assertEquals(2_000L, rows.first { it.metric == SurveyMetric.LTE_RSRP }.measuredElapsedNs)
    }

    @Test fun wcdmaPlaceholderDropped() {
        // S24 placeholder pair: RSCP -24 is implausible; Ec/No 0 alone passes Plausibility, but a placeholder primary
        // makes the whole measurement a placeholder, so nothing of that cell becomes a row.
        assertTrue(SummaryRows.cellular(sim(listOf(cell(Rat.UMTS, CellSignal(rscpDbm = Dbm(-24), ecNoDb = Db(0.0)))))).isEmpty())
    }

    @Test fun implausiblePrimaryDropsTheCell() {
        val rows = SummaryRows.cellular(sim(listOf(cell(Rat.LTE, CellSignal(rsrpDbm = Dbm(-20), rsrqDb = Db(-11.0))))))
        assertTrue(rows.isEmpty())
    }

    @Test fun implausibleSecondaryAloneDropped() {
        val rows = SummaryRows.cellular(sim(listOf(cell(Rat.LTE, CellSignal(rsrpDbm = Dbm(-95), rsrqDb = Db(-60.0))))))
        assertEquals(listOf(SurveyMetric.LTE_RSRP), rows.map { it.metric })
    }

    @Test fun missingPrimaryKeepsPlausibleSecondaries() {
        val rows = SummaryRows.cellular(sim(listOf(cell(Rat.LTE, CellSignal(rsrqDb = Db(-11.0))))))
        assertEquals(listOf(SurveyMetric.LTE_RSRQ), rows.map { it.metric })
    }

    @Test fun noServiceGivesNoRows() {
        assertTrue(SummaryRows.cellular(sim(emptyList())).isEmpty())
        assertTrue(SummaryRows.cellular(sim(listOf(cell(Rat.LTE, CellSignal(rsrpDbm = Dbm(-95)), registered = false)))).isEmpty())
    }

    @Test fun slot2IgnoredBeyondSim2() {
        assertTrue(SummaryRows.cellular(sim(listOf(cell(Rat.LTE, CellSignal(rsrpDbm = Dbm(-95)))), slot = 2)).isEmpty())
    }

    private fun ap(ssid: String?, bssid: String, rssi: Int, tsUs: Long = 5L) =
        WifiApReading(ssid, bssid, Dbm(rssi), Mhz(2412.0), scanTimestampUs = tsUs)

    @Test fun watchedSsidTakesStrongestBssid() {
        val rows = SummaryRows.wifi(listOf(ap("Home", "aa:01", -70, 7L), ap("Home", "aa:02", -60, 9L)), setOf("Home"))
        assertEquals(1, rows.size)
        val r = rows.single()
        assertEquals(TargetKey.WifiSsid("Home"), r.target)
        assertEquals(SurveyMetric.WIFI_RSSI, r.metric)
        assertEquals(-60.0, r.value, 1e-9)
        assertEquals(9_000L, r.measuredElapsedNs)
    }

    @Test fun unwatchedSsidIgnored() {
        assertTrue(SummaryRows.wifi(listOf(ap("Other", "aa:01", -50), ap(null, "aa:03", -40), ap("", "aa:04", -40)), setOf("Home")).isEmpty())
    }

    @Test fun connectedLinkRow() {
        val rows = SummaryRows.wifi(listOf(WifiLinkReading("Home", "aa:01", Dbm(-55), Mhz(5180.0)), WifiLinkLost), emptySet())
        assertEquals(1, rows.size)
        assertEquals(TargetKey.WifiConnected, rows.single().target)
        assertEquals(-55.0, rows.single().value, 1e-9)
    }

    @Test fun gnssRowsWithoutPosition() {
        val sats = (1..5).map { GnssSatReading(it, Constellation.GPS, DbHz(30.0 + it), usedInFix = it <= 4, elevationDeg = 40f, azimuthDeg = 90f) }
        val fix = GnssFixReading("gps", 30.0, 31.0, 0L, 900L, 5f)
        val rows = SummaryRows.gnss(sats + fix + GnssEngineInfo(true, 1000, 3), nowElapsedNs = 1_000L)
        assertEquals(setOf(SurveyMetric.GNSS_TOP4_CN0, SurveyMetric.GNSS_USED), rows.map { it.metric }.toSet())
        assertTrue(rows.all { it.target == TargetKey.Gnss })
        val m = rows.byMetric()
        m.check(SurveyMetric.GNSS_TOP4_CN0, 33.5); m.check(SurveyMetric.GNSS_USED, 4.0)
        assertTrue(rows.none { it.value == 30.0 || it.value == 31.0 })
    }

    @Test fun gnssWithoutSatellitesGivesNoRows() {
        assertTrue(SummaryRows.gnss(listOf(GnssEngineInfo(true, null, 0)), nowElapsedNs = 0L).isEmpty())
    }

    @Test fun bleOnlyTargetsLatestAdvert() {
        val items = listOf(
            BleAdvReading("aa:bb:cc:dd:ee:01", Dbm(-65), timestampNs = 200L),
            BleAdvReading("AA:BB:CC:DD:EE:01", Dbm(-70), timestampNs = 100L),
            BleAdvReading("AA:BB:CC:DD:EE:02", Dbm(-40), timestampNs = 300L),
            BleScanInfo(true, 1, 1, 0L, null, true, 3),
        )
        val rows = SummaryRows.ble(items, setOf("AA:BB:CC:DD:EE:01"))
        assertEquals(1, rows.size)
        assertEquals(TargetKey.Ble("AA:BB:CC:DD:EE:01"), rows.single().target)
        assertEquals(-65.0, rows.single().value, 1e-9)
        assertEquals(200L, rows.single().measuredElapsedNs)
    }

    @Test fun bleAdvertWithoutRssiIsNotAValue() {
        // Build 20b, F20-1: the newest advert had RSSI 127 (null); the newest one with a value is used.
        val items = listOf(
            BleAdvReading("AA:BB:CC:DD:EE:01", Dbm(-65), timestampNs = 100L),
            BleAdvReading("AA:BB:CC:DD:EE:01", null, timestampNs = 200L),
            BleAdvReading("AA:BB:CC:DD:EE:02", null, timestampNs = 300L),
        )
        val rows = SummaryRows.ble(items, setOf("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:02"))
        assertEquals(1, rows.size)
        assertEquals(-65.0, rows.single().value, 1e-9)
        assertEquals(100L, rows.single().measuredElapsedNs)
    }
}
