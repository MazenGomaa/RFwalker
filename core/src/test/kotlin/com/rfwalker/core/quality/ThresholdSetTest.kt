package com.rfwalker.core.quality

import com.rfwalker.core.cellular.MetricKind
import com.rfwalker.core.cellular.MetricValue
import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.cellular.Thresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThresholdSetTest {
    private val d = ThresholdSet.DEFAULTS

    @Test fun defaultsMatchTodaysConstants() {
        val expected = mapOf(
            ThresholdKey.LTE_RSRP to Thresholds(-80.0, -90.0, -100.0),
            ThresholdKey.LTE_RSRQ to Thresholds(-10.0, -15.0, -20.0),
            ThresholdKey.LTE_SINR to Thresholds(20.0, 13.0, 0.0),
            ThresholdKey.UMTS_RSCP to Thresholds(-75.0, -85.0, -100.0),
            ThresholdKey.UMTS_ECNO to Thresholds(-6.0, -10.0, -14.0),
            ThresholdKey.GSM_RSSI to Thresholds(-70.0, -85.0, -100.0),
            ThresholdKey.NR_RSRP to Thresholds(-80.0, -90.0, -100.0),
            ThresholdKey.NR_RSRQ to Thresholds(-10.0, -15.0, -20.0),
            ThresholdKey.NR_SINR to Thresholds(20.0, 13.0, 0.0),
            ThresholdKey.WIFI_RSSI to Thresholds(-50.0, -67.0, -80.0),
            ThresholdKey.BLE_RSSI to Thresholds(-60.0, -75.0, -90.0),
            ThresholdKey.GNSS_CN0 to Thresholds(38.0, 30.0, 22.0),
        )
        assertEquals(ThresholdKey.entries.toList(), expected.keys.toList())
        expected.forEach { (k, t) -> assertEquals(k.name, t, d[k]) }
        assertTrue(d.edited().isEmpty())
    }

    @Test fun jsonRoundTripKeepsOnlyEdited() {
        val s = d.with(ThresholdKey.WIFI_RSSI, Thresholds(-55.0, -67.0, -80.0))
        val json = s.toJson()
        assertTrue(json, json.contains("\"WIFI_RSSI\""))
        ThresholdKey.entries.filter { it != ThresholdKey.WIFI_RSSI }
            .forEach { assertFalse(json, json.contains("\"${it.name}\"")) }
        assertEquals(s, ThresholdSet.parse(json))
        assertEquals(setOf(ThresholdKey.WIFI_RSSI), ThresholdSet.parse(json).edited())
    }

    @Test fun parseNullOrGarbageGivesDefaults() {
        listOf(null, "", "{", "[]").forEach { assertEquals(it.toString(), d, ThresholdSet.parse(it)) }
    }

    @Test fun parseBadEntryFallsBackPerKey() {
        val s = ThresholdSet.parse("""{"BLE_RSSI":[-70,-60,-90],"GNSS_CN0":[40,30,20],"NOPE":[1,2,3]}""")
        assertEquals(d[ThresholdKey.BLE_RSSI], s[ThresholdKey.BLE_RSSI])
        assertEquals(Thresholds(40.0, 30.0, 20.0), s[ThresholdKey.GNSS_CN0])
        assertEquals(setOf(ThresholdKey.GNSS_CN0), s.edited())
    }

    @Test fun parseMissingOrWrongTypeFallsBack() {
        val s = ThresholdSet.parse("""{"LTE_RSRP":[-80,-90],"LTE_RSRQ":"x","LTE_SINR":[20,"a",0]}""")
        assertEquals(d, s)
    }

    @Test fun parseOutOfRangeFallsBack() {
        assertEquals(d, ThresholdSet.parse("""{"WIFI_RSSI":[-20,-67,-80]}"""))
    }

    @Test fun stepRefusesOrderBreak() {
        assertNull(d.step(ThresholdKey.WIFI_RSSI, Cut.GOOD, 17))
    }

    @Test fun stepRefusesRangeExit() {
        assertNull(d.step(ThresholdKey.WIFI_RSSI, Cut.FAIR, -21))
    }

    @Test fun stepMovesOneCut() {
        val s = d.step(ThresholdKey.LTE_RSRP, Cut.EXCELLENT, -1)!!
        assertEquals(Thresholds(-81.0, -90.0, -100.0), s[ThresholdKey.LTE_RSRP])
        ThresholdKey.entries.filter { it != ThresholdKey.LTE_RSRP }.forEach { assertEquals(d[it], s[it]) }
    }

    @Test fun resetRestoresDefault() {
        val s = d.step(ThresholdKey.LTE_RSRP, Cut.EXCELLENT, -1)!!.reset(ThresholdKey.LTE_RSRP)
        assertEquals(d, s)
        assertTrue(s.edited().isEmpty())
    }

    @Test fun qualityTableUsesNrKeys() {
        val q = d.with(ThresholdKey.NR_RSRP, Thresholds(-70.0, -90.0, -100.0)).quality()
        assertEquals(Quality.GOOD, q.classify(MetricValue(MetricKind.NR_RSRP, -75.0)))
        assertEquals(Quality.EXCELLENT, q.classify(MetricValue(MetricKind.RSRP, -75.0)))
    }

    @Test fun keyOfMetricKind() {
        assertEquals(ThresholdKey.LTE_RSRP, ThresholdKey.of(MetricKind.RSRP))
        assertEquals(ThresholdKey.NR_SINR, ThresholdKey.of(MetricKind.NR_SINR))
        assertEquals(ThresholdKey.GSM_RSSI, ThresholdKey.of(MetricKind.GSM_RSSI))
    }

    @Test fun rangeLabelsWifiDefaults() {
        val l = RangeLabels.of(d[ThresholdKey.WIFI_RSSI], "dBm")
        assertEquals("≥ −50", l[Quality.EXCELLENT])
        assertEquals("−50…−67", l[Quality.GOOD])
        assertEquals("−67…−80", l[Quality.FAIR])
        assertEquals("< −80", l[Quality.POOR])
    }

    @Test fun thresholdTextUsesTrueMinusAndNoDecimals() {
        assertEquals("−80", thresholdText(-80.0))
        assertEquals("38", thresholdText(38.0))
        assertEquals("−6.5", thresholdText(-6.5))
    }

    @Test fun rangeLabelsPositiveValues() {
        val l = RangeLabels.of(d[ThresholdKey.GNSS_CN0], "dB-Hz")
        assertEquals("≥ 38", l[Quality.EXCELLENT])
        assertEquals("< 22", l[Quality.POOR])
    }
}

class ThresholdsAtStartTest {
    private val d = ThresholdSet.DEFAULTS

    @Test fun sameAsNow() {
        assertEquals(listOf("Thresholds at start: same as now"), ThresholdsAtStart.lines(d, d))
    }

    @Test fun oneLinePerDifferingKey() {
        val start = d.with(ThresholdKey.WIFI_RSSI, Thresholds(-55.0, -67.0, -80.0))
            .with(ThresholdKey.GNSS_CN0, Thresholds(40.0, 30.0, 22.0))
        assertEquals(
            listOf("Thresholds at start:", "Wi-Fi RSSI −55 / −67 / −80 dBm", "GNSS C/N0 40 / 30 / 22 dB-Hz"),
            ThresholdsAtStart.lines(start, d),
        )
    }

    @Test fun noSnapshotNoLines() {
        assertEquals(emptyList<String>(), ThresholdsAtStart.lines(null, d))
    }
}
