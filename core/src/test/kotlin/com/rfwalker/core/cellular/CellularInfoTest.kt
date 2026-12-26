package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellularPhoneCaps
import com.rfwalker.core.model.DataEvent
import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.EmergencyNumberInfo
import com.rfwalker.core.model.IfaceCounters
import com.rfwalker.core.model.PhoneNumberStatus
import com.rfwalker.core.model.SimDetails
import com.rfwalker.core.model.withEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Build 11: SIM / carrier info, data state, carrier config, emergency numbers, phone card, mobile traffic. */
class CellularInfoTest {
    private fun rows(r: List<Pair<String, String?>>) = r.toMap()

    // ---- labels ----

    @Test fun simStateLabels() {
        assertEquals("absent", CellularInfoLabels.simState(1))
        assertEquals("ready", CellularInfoLabels.simState(5))
        assertEquals("card restricted", CellularInfoLabels.simState(9))
        assertEquals("code 42", CellularInfoLabels.simState(42))
    }

    @Test fun subscriptionLabels() {
        assertEquals("local SIM", CellularInfoLabels.subscriptionType(0))
        assertEquals("remote SIM", CellularInfoLabels.subscriptionType(1))
        assertEquals("data centric", CellularInfoLabels.usageSetting(3))
        assertEquals("voice centric", CellularInfoLabels.usageSetting(2))
        assertEquals("allowed", CellularInfoLabels.dataRoamingSetting(1))
        assertEquals("not allowed", CellularInfoLabels.dataRoamingSetting(0))
        assertEquals("voice, SMS, data", CellularInfoLabels.serviceCapabilities(listOf(1, 2, 3)))
        assertEquals("none", CellularInfoLabels.serviceCapabilities(emptyList()))
        assertEquals("manual", CellularInfoLabels.networkSelection(2))
        assertEquals("automatic", CellularInfoLabels.networkSelection(1))
    }

    @Test fun dataLabels() {
        assertEquals("connected", CellularInfoLabels.dataState(2))
        assertEquals("suspended", CellularInfoLabels.dataState(3))
        assertEquals("handover in progress", CellularInfoLabels.dataState(5))
        assertEquals("unknown", CellularInfoLabels.dataState(-1))
        assertEquals("down and up", CellularInfoLabels.dataActivity(3))
        assertEquals("dormant", CellularInfoLabels.dataActivity(4))
        assertEquals("idle", CellularInfoLabels.callState(0))
        assertEquals("in a call", CellularInfoLabels.callState(2))
        assertEquals("ringing", CellularInfoLabels.callState(1))
    }

    @Test fun phoneLabels() {
        assertEquals("GSM", CellularInfoLabels.phoneType(1))
        assertEquals("none", CellularInfoLabels.phoneType(0))
        assertEquals("allowed", CellularInfoLabels.multiSim(0))
        assertEquals("not supported by the carrier", CellularInfoLabels.multiSim(2))
        assertEquals("calling", CellularInfoLabels.feature("android.hardware.telephony.calling"))
        assertEquals("android.hardware.telephony.new", CellularInfoLabels.feature("android.hardware.telephony.new"))
    }

    @Test fun emergencyLabelsDecodeBitsAndLists() {
        assertEquals("police, ambulance, fire", CellularInfoLabels.emergencyCategories(listOf(1, 2, 4)))
        assertEquals("unspecified", CellularInfoLabels.emergencyCategories(listOf(0)))
        assertEquals("marine guard, mountain rescue, code 128", CellularInfoLabels.emergencyCategories(listOf(8, 16, 128)))
        assertEquals("network, SIM, database", CellularInfoLabels.emergencySources(listOf(1, 2, 4)))
        assertEquals("modem config, default", CellularInfoLabels.emergencySources(listOf(8, 16)))
        assertEquals("emergency", CellularInfoLabels.emergencyRouting(1))
        assertEquals("normal call", CellularInfoLabels.emergencyRouting(2))
        assertEquals("unknown", CellularInfoLabels.emergencyRouting(0))
    }

    @Test fun nrAvailabilityLabels() {
        assertEquals("NSA, SA", CarrierConfigKeys.label("carrier_nr_availabilities_int_array", "[1, 2]"))
        assertEquals("NSA", CarrierConfigKeys.label("carrier_nr_availabilities_int_array", "[1]"))
        assertEquals("none", CarrierConfigKeys.label("carrier_nr_availabilities_int_array", "[]"))
        assertEquals("[-110, -90]", CarrierConfigKeys.label("5g_nr_ssrsrp_thresholds_int_array", "[-110, -90]"))
    }

    // ---- carrier config values ----

    @Test fun configValuesFormattedRaw() {
        assertEquals("true", ConfigValues.format(true))
        assertEquals("[-128, -118, -108, -98]", ConfigValues.format(intArrayOf(-128, -118, -108, -98)))
        assertEquals("[a, b]", ConfigValues.format(arrayOf("a", "b")))
        assertEquals("[1, 2]", ConfigValues.format(longArrayOf(1, 2)))
        assertEquals("[true, false]", ConfigValues.format(booleanArrayOf(true, false)))
        assertEquals("Vodafone", ConfigValues.format("Vodafone"))
        assertNull(ConfigValues.format(null))
    }

    @Test fun everyConfigKeyHasALabelAndKeysAreUnique() {
        assertTrue(CarrierConfigKeys.all.size >= 15)
        assertEquals(CarrierConfigKeys.all.size, CarrierConfigKeys.all.map { it.key }.toSet().size)
        CarrierConfigKeys.all.forEach { assertTrue(it.label.isNotBlank()) }
    }

    // ---- data state fold and events ----

    @Test fun dataEventsFoldIntoDataInfo() {
        var d = DataInfo()
        d = d.withEvent(DataEvent.Connection(state = 2, networkType = 13))
        d = d.withEvent(DataEvent.Activity(3))
        d = d.withEvent(DataEvent.Call(0))
        d = d.withEvent(DataEvent.ActiveDataSub(2))
        d = d.withEvent(DataEvent.UserMobileData(true))
        d = d.withEvent(DataEvent.Snapshot(voiceNetworkType = 13, dataNetworkType = 20, dataEnabled = true))
        assertEquals(DataInfo(2, 13, 3, 0, 2, true, 13, 20, true), d)
        // A snapshot that could not read a value keeps the earlier one, never a guess and never a reset to null.
        assertEquals(20, d.withEvent(DataEvent.Snapshot(null, null, null)).dataNetworkTypeNow)
    }

    @Test fun dataChangesProduceEventLines() {
        val before = DataInfo(dataState = 2, callState = 0, activeDataSubId = 2)
        assertEquals(emptyList<String>(), DataStateEvents.diff(3, before, before.copy(dataActivity = 1)))
        assertEquals(listOf("SIM 3 data connecting -> connected"), DataStateEvents.diff(3, DataInfo(dataState = 1), DataInfo(dataState = 2)))
        assertEquals(listOf("SIM 3 call started (in a call)"), DataStateEvents.diff(3, before, before.copy(callState = 2)))
        assertEquals(listOf("SIM 3 call ended"), DataStateEvents.diff(3, before.copy(callState = 2), before))
        assertEquals(listOf("SIM 3 active data SIM subId 2 -> 3"), DataStateEvents.diff(3, before, before.copy(activeDataSubId = 3)))
        // The first value of a SIM is not a change.
        assertEquals(emptyList<String>(), DataStateEvents.diff(3, null, before))
        assertEquals(emptyList<String>(), DataStateEvents.diff(3, DataInfo(), before))
    }

    // ---- rows ----

    @Test fun simDetailsRows() {
        val d = SimDetails(
            subscriptionId = 2, slotIndex = 1, carrierId = 1911, countryIso = "eg", cardId = 1, portIndex = 0,
            dataRoamingSetting = 0, usageSetting = 3, opportunistic = false, inGroup = false, subscriptionType = 0,
            serviceCapabilities = listOf(1, 2, 3), simState = 5, simCarrierId = 1911, simCarrierName = "Vodafone EG",
            simSpecificCarrierId = 1911, simSpecificCarrierName = "Vodafone EG", simOperator = "60202",
            simOperatorName = "Vodafone", simCountryIso = "eg", networkOperator = "60202", networkOperatorName = "Vodafone",
            networkCountryIso = "eg", networkRoaming = false, dataRoamingEnabled = false,
            phoneNumber = "+201000000000", phoneNumberStatus = PhoneNumberStatus.OK,
        )
        val r = rows(CellularInfoRows.sim(d))
        assertEquals("+201000000000", r["Phone number"])
        assertEquals("ready", r["SIM state"])
        assertEquals("Vodafone EG (1911)", r["Carrier (Android ID)"])
        assertEquals("same as carrier", r["MVNO / specific carrier"])
        assertEquals("Vodafone · 602-02 · EG", r["SIM operator"])
        assertEquals("Vodafone · 602-02 · EG", r["Network operator"])
        assertEquals("no", r["Roaming (network)"])
        assertEquals("not allowed (setting) · off", r["Data roaming"])
        assertEquals("data centric", r["Usage setting"])
        assertEquals("voice, SMS, data", r["Services"])
        assertEquals("card 1 · port 0 · local SIM", r["Card"])
        assertEquals("no", r["Opportunistic"])
    }

    @Test fun phoneNumberStatusText() {
        fun num(s: PhoneNumberStatus, n: String? = null) =
            rows(CellularInfoRows.sim(SimDetails(1, 0, phoneNumber = n, phoneNumberStatus = s)))["Phone number"]
        assertNull(num(PhoneNumberStatus.EMPTY))
        assertEquals("— (permission not given)", num(PhoneNumberStatus.NO_PERMISSION))
        assertNull(num(PhoneNumberStatus.ERROR))
    }

    @Test fun mvnoDiffersFromCarrier() {
        val d = SimDetails(1, 0, simCarrierId = 1, simCarrierName = "Big", simSpecificCarrierId = 7, simSpecificCarrierName = "Small MVNO")
        assertEquals("Small MVNO (7)", rows(CellularInfoRows.sim(d))["MVNO / specific carrier"])
    }

    @Test fun dataRows() {
        val r = rows(CellularInfoRows.data(DataInfo(2, 13, 3, 0, 2, true, 13, 20, true), subscriptionId = 3))
        assertEquals("connected · LTE", r["Data connection"])
        assertEquals("down and up", r["Data activity"])
        assertEquals("idle", r["Call"])
        assertEquals("subId 2 (another SIM)", r["Data in use on"])
        assertEquals("on", r["Mobile data (user switch)"])
        assertEquals("LTE / NR", r["Voice / data network now"])
        assertEquals("yes", r["Data enabled"])
        assertEquals("this SIM", rows(CellularInfoRows.data(DataInfo(activeDataSubId = 3), 3))["Data in use on"])
        assertNull(rows(CellularInfoRows.data(null, 3))["Data connection"])
    }

    @Test fun emergencyRows() {
        val list = listOf(
            EmergencyNumberInfo("122", "eg", "", listOf(1), listOf(2, 4), 1, emptyList()),
            EmergencyNumberInfo("112", "", "", listOf(0), listOf(16), 0, listOf("urn:service:sos")),
        )
        val r = CellularInfoRows.emergency(list)
        assertEquals("122" to "police · from SIM, database · emergency routing · EG", r[0])
        assertEquals("112" to "unspecified · from default · urn:service:sos", r[1])
    }

    @Test fun phoneCapsRows() {
        val caps = CellularPhoneCaps(
            activeModemCount = 2, supportedModemCount = 2, phoneType = 1, voiceCapable = true, smsCapable = true,
            dataCapable = true, concurrentVoiceData = true, multiSimSupport = 0, worldPhone = false, rttSupported = true,
            hearingAidSupported = true, slicingConfigSupported = false, typeAllocationCodes = listOf("35123456", null),
            maxActiveSubscriptions = 2, defaultVoiceSubId = 3, defaultSmsSubId = 3, defaultDataSubId = 2,
            activeDataSubId = 2, features = linkedMapOf("android.hardware.telephony.calling" to true),
        )
        val r = rows(CellularInfoRows.phone(caps))
        assertEquals("2 of 2", r["Modems active / supported"])
        assertEquals("GSM", r["Phone type"])
        assertEquals("allowed", r["Multi-SIM"])
        assertEquals("slot 1: 35123456 · slot 2: —", r["Type allocation code (TAC)"])
        assertEquals("voice subId 3 · SMS subId 3 · data subId 2", r["Default SIMs"])
        assertEquals("yes", r["Voice and data at once"])
        assertEquals("yes", CellularInfoRows.features(caps).toMap()["calling"])
    }

    @Test fun carrierConfigRowsKeepRawValuesAndMarkEmptyStrings() {
        val r = rows(
            CellularInfoRows.carrierConfig(
                listOf(
                    com.rfwalker.core.model.CarrierConfigEntry("carrier_volte_available_bool", "true"),
                    com.rfwalker.core.model.CarrierConfigEntry("carrier_name_string", ""),
                    com.rfwalker.core.model.CarrierConfigEntry("carrier_config_version_string", null),
                ),
            ),
        )
        assertEquals("true", r["VoLTE available"])
        assertEquals("(empty)", r["Carrier name (config)"])
        assertNull(r["Config version"])
    }

    @Test fun rawDumpHasDataLineAndInfoBlock() {
        val sim = com.rfwalker.core.model.SimCellReading(
            3, 0, "Op", null, true, null, com.rfwalker.core.model.DisplayOverride.NONE, emptyList(), emptyList(), null,
            data = DataInfo(dataState = 2, dataNetworkType = 13, callState = 0),
        )
        val dump = RawDump.format(0, 0, listOf(sim), demo = false)
        assertTrue(dump, dump.contains("Data: state=2 (connected) type=13 (LTE)"))
        val info = RawDump.formatInfo(
            sims = listOf(SimDetails(3, 0, simState = 5, rawDump = "SubscriptionInfo{x}")),
            configs = mapOf(3 to listOf(com.rfwalker.core.model.CarrierConfigEntry("carrier_volte_available_bool", "true")), 4 to null),
            phone = CellularPhoneCaps(phoneType = 1),
            emergency = mapOf(3 to listOf(EmergencyNumberInfo("112", "", "", listOf(0), listOf(16), 1, emptyList()))),
        )
        assertTrue(info, info.contains("SubscriptionInfo{x}"))
        assertTrue(info, info.contains("carrier_volte_available_bool = true"))
        assertTrue(info, info.contains("subId=4: not available"))
        assertTrue(info, info.contains("phoneType=1"))
        assertTrue(info, info.contains("112 categories=[0] sources=[16] routing=1"))
    }

    // ---- mobile traffic ----

    @Test fun trafficTrackerRatesAndHistory() {
        val t = TrafficTracker(windowNs = 3_000_000_000L)
        assertNull(t.add(IfaceCounters("rmnet0", 1_000, 100), 1_000_000_000L))
        val r = t.add(IfaceCounters("rmnet0", 3_000, 600), 2_000_000_000L)!!
        assertEquals(2_000.0, r.rxBytesPerSec!!, 0.01)
        assertEquals(500.0, r.txBytesPerSec!!, 0.01)
        t.add(IfaceCounters("rmnet0", 4_000, 700), 3_000_000_000L)
        t.add(IfaceCounters("rmnet0", 5_000, 800), 6_000_000_000L)
        // Older than the window: dropped.
        assertEquals(listOf(3_000_000_000L, 6_000_000_000L), t.history().map { it.elapsedNs })
        // Another interface: no rate across the change, history kept.
        assertNull(t.add(IfaceCounters("rmnet1", 10, 10), 7_000_000_000L))
        t.clear()
        assertTrue(t.history().isEmpty())
    }
}
