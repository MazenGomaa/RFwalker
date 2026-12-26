package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CsgInfo
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.RegistrationEntry
import com.rfwalker.core.model.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellularRowsTest {
    private fun List<Pair<String, String?>>.value(label: String): String? {
        val hits = filter { it.first == label }
        check(hits.size == 1) { "expected one row '$label', found ${hits.size} in $this" }
        return hits.single().second
    }

    private fun lte(status: Int? = 1, signal: CellSignal = CellSignal(), id: CellIdentity? = null) = CellObservation(
        id ?: CellIdentity(Rat.LTE, "602", "01", 100, 1, 10, 1300),
        signal, true, null, "raw", status,
    )

    @Test fun mhzTrimsTrailingZero() {
        assertEquals("20 MHz", CellularRows.mhz(20000))
        assertEquals("1.4 MHz", CellularRows.mhz(1400))
        assertEquals("—", CellularRows.mhz(null))
    }

    @Test fun lteCellExtras() {
        val c = lte(
            status = 2,
            signal = CellSignal(level = 3, asu = 45, cqi = 11, cqiTableIndex = 2, timingAdvance = 7),
            id = CellIdentity(
                Rat.LTE, "602", "01", 100, 1, 10, 1300, operatorLong = "Orange EG", operatorShort = "Orange",
                additionalPlmns = listOf("60203", "60204"), csg = CsgInfo(true, "Home", 77),
            ),
        )
        val r = CellularRows.cellExtras(c)
        assertEquals("secondary serving", r.value("Connection"))
        assertEquals("3 of 4", r.value("Bars"))
        assertEquals("45", r.value("ASU"))
        assertEquals("11 (table 2)", r.value("CQI"))
        assertEquals("7", r.value("Timing advance"))
        assertEquals("Orange EG / Orange", r.value("Operator (cell)"))
        assertEquals("602-03, 602-04", r.value("Other PLMNs"))
        assertEquals("yes · Home · 77", r.value("Closed subscriber group"))
    }

    @Test fun missingValuesAreNullRows() {
        val r = CellularRows.cellExtras(lte(status = null))
        assertNull(r.value("Connection"))
        assertNull(r.value("Bars"))
        assertNull(r.value("CQI"))
        assertNull(r.value("Other PLMNs"))
        assertNull(r.value("Closed subscriber group"))
    }

    @Test fun nrExtras() {
        val c = CellObservation(
            CellIdentity(Rat.NR, "602", "01", 100, 1, 10, 636666),
            CellSignal(csiCqiReport = listOf(9, 12), csiCqiTableIndex = 1, timingAdvanceMicros = 15, level = 4),
            true, null, "raw", 1,
        )
        val r = CellularRows.cellExtras(c)
        assertEquals("primary serving", r.value("Connection"))
        assertEquals("9, 12 (table 1)", r.value("CSI-CQI"))
        assertEquals("15 µs", r.value("Timing advance"))
        assertTrue(r.none { it.first == "Closed subscriber group" }) // NR has no CSG
    }

    @Test fun signalLegRows() {
        val r = CellularRows.signalLeg(CellSignal(level = 2, asu = 40, csiCqiReport = listOf(7), timingAdvanceMicros = 3), Rat.NR)
        assertEquals("2 of 4", r.value("Bars"))
        assertEquals("7", r.value("CSI-CQI"))
        assertEquals("3 µs", r.value("Timing advance"))
    }

    @Test fun carrierAggregationRows() {
        val cells = listOf(
            lte(status = 1),
            CellObservation(CellIdentity(Rat.LTE, "602", "01", 100, 2, 20, 300), CellSignal(), false, null, "raw", 2),
        )
        val sv = ServiceInfo(true, false, null, cellBandwidthsKhz = listOf(20000, 10000))
        val r = CellularRows.carrierAggregation(CarrierAggregation.view(cells, sv, DisplayOverride.LTE_CA))
        assertEquals("LTE B3 · ch 1300 · PCI 10 · 20 MHz", r.value("Primary (PCC)"))
        assertEquals("LTE B1 · ch 300 · PCI 20 · 10 MHz", r.value("Secondary 1 (SCC)"))
        assertEquals("30 MHz", r.value("Total bandwidth"))
        assertEquals("display override, secondary serving cell, 2 cell bandwidths", r.value("Reported by"))
        assertTrue(r.none { it.first == "Cell bandwidths" }) // all paired
    }

    @Test fun carrierAggregationRowsWithoutCa() {
        val sv = ServiceInfo(true, false, null, cellBandwidthsKhz = listOf(20000, 100000))
        val r = CellularRows.carrierAggregation(CarrierAggregation.view(listOf(lte()), sv, DisplayOverride.NR_NSA))
        assertEquals("no carrier aggregation reported", r.value("Reported by"))
        assertEquals("20, 100 MHz (not matched to cells)", r.value("Cell bandwidths"))
        assertNull(r.value("Total bandwidth"))
    }

    @Test fun registrationRows() {
        val sv = ServiceInfo(
            inService = true, roaming = false, operatorName = "Vodafone EG", state = 0, operatorShort = "Vodafone",
            operatorNumeric = "60202", isManualSelection = false, isSearching = false, channelNumber = 1300,
            duplexMode = 1, nonTerrestrial = false,
            registrations = listOf(
                RegistrationEntry(
                    domain = 1, transport = 1, accessNetworkTech = 13, availableServices = listOf(1, 3),
                    registeredPlmn = "60202", isRegistered = true, isRoaming = false, networkRegistered = true,
                    rejectCause = 0, rawDump = "x",
                ),
                RegistrationEntry(
                    domain = 2, transport = 2, accessNetworkTech = 18, availableServices = listOf(2),
                    isRegistered = true, rawDump = "y",
                ),
            ),
        )
        val r = CellularRows.registration(sv, displayNetworkType = 13)
        assertEquals("In service", r.value("State"))
        assertEquals("Vodafone EG / Vodafone · 602-02", r.value("Network"))
        assertEquals("automatic", r.value("Network selection"))
        assertEquals("1300", r.value("Primary channel"))
        assertEquals("FDD", r.value("Duplex"))
        assertEquals("no", r.value("Satellite (NTN)"))
        assertEquals("LTE", r.value("Network type (display info)"))
        assertEquals(
            "LTE · registered · not roaming · voice, SMS · PLMN 602-02 · reject cause 0",
            r.value("CS (voice) · Cellular (WWAN)"),
        )
        assertEquals("IWLAN · registered · data", r.value("PS (data) · Wi-Fi calling (WLAN)"))
    }

    @Test fun registrationRowsBeforeServiceState() {
        val r = CellularRows.registration(null, null)
        assertNull(r.value("State"))
    }
}

class RawDumpBuild10Test {
    @Test fun dumpHasServiceStateRegistrationsAndEverySignalLeg() {
        val sv = ServiceInfo(
            true, false, "Op", rawDump = "ServiceState:{raw}",
            registrations = listOf(RegistrationEntry(domain = 2, rawDump = "NetworkRegistrationInfo:{ps}")),
        )
        val sim = com.rfwalker.core.model.SimCellReading(
            1, 0, "Op", com.rfwalker.core.model.Plmn("602", "01"), true, sv, DisplayOverride.NONE, emptyList(),
            listOf(
                com.rfwalker.core.model.CellSignalLeg(Rat.LTE, CellSignal(level = 3)),
                com.rfwalker.core.model.CellSignalLeg(Rat.NR, CellSignal(level = 2)),
            ),
            "SignalStrength:{x}", signalTimestampMillis = 900L, displayNetworkType = 13,
        )
        val text = RawDump.format(1_700_000_000_000L, 1_000_000_000L, listOf(sim), demo = false)
        assertTrue(text.contains("ServiceState:{raw}"))
        assertTrue(text.contains("NetworkRegistrationInfo:{ps}"))
        assertTrue(text.contains("SignalStrength leg 1 LTE:"))
        assertTrue(text.contains("SignalStrength leg 2 NR:"))
        assertTrue(text.contains("SignalStrength timestamp: 900 ms"))
        assertTrue(text.contains("Display network type: 13 (LTE)"))
    }
}
