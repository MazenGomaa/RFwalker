package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TargetsTest {
    @Test fun keysRoundTrip() {
        val keys = listOf(
            TargetKey.CellSim(1), TargetKey.CellSim(2), TargetKey.WifiConnected,
            TargetKey.WifiSsid("Home"), TargetKey.Ble("AA:BB:CC:DD:EE:FF"), TargetKey.Gnss,
        )
        for (k in keys) assertEquals(k, TargetKey.parse(k.text))
        assertEquals("CELL:SIM1", TargetKey.CellSim(1).text)
        assertEquals("WIFI:CONNECTED", TargetKey.WifiConnected.text)
        assertEquals("WIFI:SSID:Home", TargetKey.WifiSsid("Home").text)
        assertEquals("GNSS", TargetKey.Gnss.text)
    }

    @Test fun ssidWithColonsAndUnicodeRoundTrips() {
        val k = TargetKey.WifiSsid("Café:5G guest")
        assertEquals("WIFI:SSID:Café:5G guest", k.text)
        assertEquals(k, TargetKey.parse(k.text))
    }

    @Test fun bleAddressUpperCased() {
        assertEquals("BLE:AA:BB:CC:DD:EE:FF", TargetKey.Ble("aa:bb:cc:dd:ee:ff").text)
        assertEquals(TargetKey.Ble("AA:BB:CC:DD:EE:FF"), TargetKey.Ble("aa:bb:cc:dd:ee:ff"))
    }

    @Test fun unknownKeyIsNull() {
        for (s in listOf("CELL:SIM3", "CELL:SIM0", "CELL:SIMx", "FOO", "", "WIFI:SSID:", "WIFI:SSID:   ", "BLE:"))
            assertNull(s, TargetKey.parse(s))
    }

    @Test(expected = IllegalArgumentException::class)
    fun simNumberMustBe1or2() { TargetKey.CellSim(3) }

    @Test(expected = IllegalArgumentException::class)
    fun blankSsidRejected() { TargetKey.WifiSsid(" ") }

    @Test fun timedLengthClamped() {
        assertEquals(10, coerceTimedLengthS(5))
        assertEquals(30, coerceTimedLengthS(30))
        assertEquals(120, coerceTimedLengthS(500))
    }

    @Test fun metricCodesUniqueAndParse() {
        val codes = SurveyMetric.entries.map { it.code }
        assertEquals(codes.size, codes.toSet().size)
        for (m in SurveyMetric.entries) assertEquals(m, SurveyMetric.fromCode(m.code))
        assertNull(SurveyMetric.fromCode("LTE.FOO"))
        assertEquals("dB-Hz", SurveyMetric.GNSS_TOP4_CN0.unit)
        assertEquals(Rat.NR, SurveyMetric.NR_SS_SINR.rat)
        assertNull(SurveyMetric.WIFI_RSSI.rat)
    }

    @Test fun primaryAndSecondaryMatchSpec() {
        assertEquals(SurveyMetric.NR_SS_RSRP, SurveyMetric.primaryFor(Rat.NR))
        assertEquals(SurveyMetric.LTE_RSRP, SurveyMetric.primaryFor(Rat.LTE))
        assertEquals(SurveyMetric.UMTS_RSCP, SurveyMetric.primaryFor(Rat.UMTS))
        assertEquals(SurveyMetric.GSM_RSSI, SurveyMetric.primaryFor(Rat.GSM))
        assertEquals(listOf(SurveyMetric.NR_SS_SINR), SurveyMetric.secondaryFor(Rat.NR))
        assertEquals(listOf(SurveyMetric.LTE_RSRQ, SurveyMetric.LTE_SINR), SurveyMetric.secondaryFor(Rat.LTE))
        assertEquals(listOf(SurveyMetric.UMTS_ECNO), SurveyMetric.secondaryFor(Rat.UMTS))
        assertEquals(emptyList<SurveyMetric>(), SurveyMetric.secondaryFor(Rat.GSM))
    }
}
