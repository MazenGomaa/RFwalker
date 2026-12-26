package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionStatsBuilderTest {
    private fun rsrp(target: String, v: Double) = StatInput(target, "LTE.RSRP", "dBm", v)

    @Test fun buildsOneRowPerTargetMetric() {
        val rows = SessionStatsBuilder.build(
            listOf(rsrp("CELL:SIM1", -100.0), rsrp("CELL:SIM1", -90.0), rsrp("CELL:SIM1", -95.0),
                StatInput("CELL:SIM1", "LTE.RSRQ", "dB", -10.0)),
            emptyMap(), emptyList(),
        )
        assertEquals(listOf("LTE.RSRP", "LTE.RSRQ"), rows.map { it.metric })
        val r = rows.first()
        assertEquals("CELL:SIM1", r.targetKey)
        assertEquals("dBm", r.unit)
        assertEquals(-95.0, r.summary.median!!, 1e-9)
        assertEquals(3, r.summary.n)
        assertNull(r.extraJson)
    }

    @Test fun insufficientDataStillStored() {
        val rows = SessionStatsBuilder.build(listOf(rsrp("CELL:SIM2", -100.0), rsrp("CELL:SIM2", -101.0)), emptyMap(), emptyList())
        assertEquals(1, rows.size)
        assertEquals(2, rows[0].summary.n)
        assertTrue(rows[0].summary.insufficient)
    }

    @Test fun cellExtrasRowForEachSimWithSamples() {
        val samples = mapOf(
            1 to listOf(CellSample(1, Rat.LTE, 10, 1300, null), CellSample(2, null, null, null, null)),
            2 to emptyList(),
        )
        val rows = SessionStatsBuilder.build(emptyList(), samples, emptyList())
        assertEquals(1, rows.size)
        val r = rows[0]
        assertEquals("CELL:SIM1", r.targetKey)
        assertEquals(EXTRAS_METRIC, r.metric)
        assertEquals(2, r.summary.n)
        assertNull(r.summary.median)
        assertTrue(r.extraJson!!.contains("\"noServicePct\":50.0"))
    }

    @Test fun ssidExtrasRowPicksBestBssid() {
        val aps = listOf(-70.0, -71.0, -72.0).map { SsidBssidRssi("Home", "aa", it) } +
            listOf(-60.0, -61.0, -62.0).map { SsidBssidRssi("Home", "bb", it) }
        val rows = SessionStatsBuilder.build(emptyList(), emptyMap(), aps)
        assertEquals(1, rows.size)
        assertEquals("WIFI:SSID:Home", rows[0].targetKey)
        assertEquals(EXTRAS_METRIC, rows[0].metric)
        assertEquals(6, rows[0].summary.n)
        assertTrue(rows[0].extraJson!!.contains("\"bestBssid\":\"bb\""))
        assertTrue(rows[0].extraJson!!.contains("\"bssidsSeen\":2"))
    }

    @Test fun outputSortedByTargetThenMetric() {
        val rows = SessionStatsBuilder.build(
            listOf(StatInput("WIFI:CONNECTED", "WIFI.RSSI", "dBm", -50.0), rsrp("CELL:SIM1", -90.0)),
            mapOf(1 to listOf(CellSample(1, Rat.LTE, 1, 1, null))), emptyList(),
        )
        assertEquals(listOf("CELL:SIM1" to EXTRAS_METRIC, "CELL:SIM1" to "LTE.RSRP", "WIFI:CONNECTED" to "WIFI.RSSI"),
            rows.map { it.targetKey to it.metric })
    }

    @Test fun gapsSkipPausedIntervals() {
        val s = 1_000_000_000L
        val g = sampleGaps(listOf(0, 2, 4, 30, 32).map { it * s }, listOf(5 * s..29 * s))
        assertEquals(5, g.samples)
        assertEquals(2.0, g.maxGapS!!, 1e-9)
        assertEquals(2.0, g.medianIntervalS!!, 1e-9)
    }

    @Test fun gapsWithoutPauseSeeTheLongGap() {
        val s = 1_000_000_000L
        val g = sampleGaps(listOf(0L, 2 * s, 14 * s), emptyList())
        assertEquals(12.0, g.maxGapS!!, 1e-9)
        assertFalse(g.medianIntervalS!! > 12.0)
    }

    @Test fun gapsOfOneSampleAreNull() {
        val g = sampleGaps(listOf(5L), emptyList())
        assertEquals(1, g.samples)
        assertNull(g.maxGapS)
        assertNull(g.medianIntervalS)
    }
}
