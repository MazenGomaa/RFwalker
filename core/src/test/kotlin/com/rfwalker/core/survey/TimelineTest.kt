package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val s = 1_000_000_000L
    private val sim1 = "CELL:SIM1"

    private fun row(t: Double, v: Double = -90.0, metric: String = "LTE.RSRP", key: String = sim1, measured: Double? = t) =
        TimelineRow(key, metric, (t * s).toLong(), measured?.let { (it * s).toLong() }, v)

    private fun times(series: TimelineSeries) = series.segments.map { seg -> seg.map { it.tNs / s } }

    @Test fun usesMeasuredTimeAndDedupes() {
        val rows = listOf(row(1.0, measured = 0.5), row(2.0, measured = 0.5), row(3.0, measured = 0.5))
        val out = Timeline.series(rows, emptyList())
        assertEquals(1, out.size)
        assertEquals(listOf(listOf(TimePoint(s / 2, -90.0, Rat.LTE))), out[0].segments)
    }

    @Test fun fallsBackToElapsedWhenMeasuredNull() {
        val rows = listOf(row(1.0, measured = null), row(1.0, measured = null), row(2.0, measured = null))
        assertEquals(listOf(listOf(1L, 2L)), times(Timeline.series(rows, emptyList()).single()))
    }

    @Test fun cellularJoinsUpToTwentySeconds() {
        // S24: the serving cell is re-measured only every 10-15 s, so those points must still form a line.
        val joined = Timeline.series(listOf(row(0.0), row(15.1), row(25.1), row(35.1), row(50.1)), emptyList()).single()
        assertEquals(listOf(listOf(0L, 15L, 25L, 35L, 50L)), times(joined))
        val split = Timeline.series(listOf(row(0.0), row(20.0), row(41.0)), emptyList()).single()
        assertEquals(listOf(listOf(0L, 20L), listOf(41L)), times(split))
    }

    @Test fun wifiGapOverTenSecondsSplits() {
        val w = { t: Double -> row(t, -60.0, "WIFI.RSSI", "WIFI:CONNECTED") }
        val out = Timeline.series(listOf(w(0.0), w(10.0), w(21.0)), emptyList()).single()
        assertEquals(listOf(listOf(0L, 10L), listOf(21L)), times(out))
    }

    @Test fun starredBleSeriesAfterWifiSortedByAddress() {
        // Build 20b, F20-8: starred Bluetooth devices get their own lines.
        val b = { t: Double, key: String, v: Double -> row(t, v, "BLE.RSSI", key) }
        val rows = listOf(
            b(0.0, "BLE:BB:00:00:00:00:02", -70.0), b(0.0, "BLE:AA:00:00:00:00:01", -60.0),
            row(0.0, -60.0, "WIFI.RSSI", "WIFI:CONNECTED"), row(0.0),
            b(1.0, "BLE:AA:00:00:00:00:01", -61.0), b(12.0, "BLE:AA:00:00:00:00:01", -62.0),
        )
        val out = Timeline.series(rows, emptyList())
        assertEquals(listOf(sim1, "WIFI:CONNECTED", "BLE:AA:00:00:00:00:01", "BLE:BB:00:00:00:00:02"), out.map { it.targetKey })
        // Same 10 s gap limit as Wi-Fi.
        assertEquals(listOf(listOf(0L, 1L), listOf(12L)), times(out[2]))
        assertTrue(out[2].segments.flatten().all { it.rat == null })
    }

    @Test fun bleSentinelFromOldSessionsIsDropped() {
        // Sessions recorded before build 20b may hold 127 ("RSSI not available") as a value.
        val rows = listOf(row(0.0, -60.0, "BLE.RSSI", "BLE:AA"), row(1.0, 127.0, "BLE.RSSI", "BLE:AA"))
        assertEquals(listOf(-60.0), Timeline.series(rows, emptyList()).single().segments.flatten().map { it.value })
    }

    @Test fun pauseSplits() {
        val out = Timeline.series(listOf(row(0.0), row(2.0), row(21.0)), listOf(3 * s..20 * s)).single()
        assertEquals(listOf(listOf(0L, 2L), listOf(21L)), times(out))
    }

    @Test fun shortPauseSplitsToo() {
        val out = Timeline.series(listOf(row(0.0), row(2.0), row(5.0)), listOf(3 * s..4 * s)).single()
        assertEquals(listOf(listOf(0L, 2L), listOf(5L)), times(out))
    }

    @Test fun onlyPrimaryMetricOfRowRat() {
        val rows = listOf(row(0.0, -12.0, "LTE.RSRQ"), row(1.0, -95.0, "NR.SS_RSRP"), row(2.0, -90.0, "LTE.RSRP"))
        val pts = Timeline.series(rows, emptyList()).single().segments.flatten()
        assertTrue(pts.none { it.value == -12.0 })
        assertEquals(setOf(Rat.NR, Rat.LTE), pts.map { it.rat }.toSet())
    }

    @Test fun nrToLteChangeSplitsSegment() {
        val rows = listOf(row(0.0, -95.0, "NR.SS_RSRP"), row(1.0, -94.0, "NR.SS_RSRP"), row(2.0, -90.0, "LTE.RSRP"))
        val segs = Timeline.series(rows, emptyList()).single().segments
        assertEquals(listOf(listOf(Rat.NR, Rat.NR), listOf(Rat.LTE)), segs.map { seg -> seg.map { it.rat } })
    }

    @Test fun wifiSeries() {
        val rows = listOf(
            row(0.0, -60.0, "WIFI.RSSI", "WIFI:CONNECTED"),
            row(1.0, -61.0, "WIFI.RSSI", "WIFI:CONNECTED"),
            row(1.0, -70.0, "WIFI.RSSI", "WIFI:SSID:home"),
            row(1.0, -90.0, "LTE.RSRP", "CELL:SIM2"),
            row(1.0, -91.0),
        )
        val out = Timeline.series(rows, emptyList())
        assertEquals(listOf(sim1, "CELL:SIM2", "WIFI:CONNECTED"), out.map { it.targetKey })
        assertEquals(listOf(TimePoint(0, -60.0, null), TimePoint(s, -61.0, null)), out[2].segments.single())
    }

    @Test fun emptyRowsNoSeries() {
        assertTrue(Timeline.series(emptyList(), emptyList()).isEmpty())
    }

    @Test fun ratSpansMergeRuns() {
        val rats = listOf(Rat.LTE, Rat.LTE, Rat.LTE, null, null, Rat.UMTS)
        val samples = rats.mapIndexed { i, r -> CellSample(i * s, r, null, null, null) }
        val spans = Timeline.ratSpans(samples, emptyList())
        assertEquals(listOf(RatSpan(0, 3 * s, Rat.LTE), RatSpan(3 * s, 5 * s, null), RatSpan(5 * s, 6 * s, Rat.UMTS)), spans)
    }

    @Test fun pauseEndsRatSpan() {
        val samples = listOf(0L, 1L, 6L).map { CellSample(it * s, Rat.LTE, null, null, null) }
        val spans = Timeline.ratSpans(samples, listOf(2 * s..5 * s))
        assertEquals(listOf(RatSpan(0, 2 * s, Rat.LTE), RatSpan(6 * s, 7 * s, Rat.LTE)), spans)
    }

    @Test fun pausedRangesPairs() {
        val r = Timeline.pausedRanges(listOf("pause" to 5L, "resume" to 9L, "pause" to 12L))
        assertEquals(listOf(5L..9L, 12L..Long.MAX_VALUE), r)
        assertEquals(listOf(1L..3L), Timeline.pausedRanges(listOf("resume" to 3L, "pause" to 1L, "mark" to 2L)))
    }

    @Test fun recordedTimeLeavesPausesOut() {
        assertEquals(49 * s, Timeline.recordedNs(0, 49 * s, emptyList()))
        assertEquals(45 * s, Timeline.recordedNs(0, 49 * s, listOf(22 * s..26 * s)))
        // Stopped while paused: the open pause ends with the session.
        assertEquals(20 * s, Timeline.recordedNs(10 * s, 49 * s, listOf(30 * s..Long.MAX_VALUE)))
    }

    @Test fun zoomInAroundFocus() {
        val v = TimelineViewport(0, 100 * s).zoom(2.0, 0.5, 0..100 * s)
        assertEquals(TimelineViewport(25 * s, 75 * s), v)
    }

    @Test fun zoomClampsToMinSpan() {
        val v = TimelineViewport(0, 100 * s).zoom(1000.0, 0.0, 0..100 * s)
        assertEquals(TimelineViewport.MIN_SPAN_NS, v.endNs - v.startNs)
        assertEquals(0L, v.startNs)
    }

    @Test fun zoomOutClampsToBounds() {
        val v = TimelineViewport(40 * s, 60 * s).zoom(0.01, 0.9, 0..100 * s)
        assertEquals(TimelineViewport(0, 100 * s), v)
    }

    @Test fun panClamps() {
        val v = TimelineViewport(20 * s, 40 * s)
        assertEquals(TimelineViewport(0, 20 * s), v.pan(-5.0, 0..100 * s))
        assertEquals(TimelineViewport(80 * s, 100 * s), v.pan(5.0, 0..100 * s))
        assertEquals(TimelineViewport(30 * s, 50 * s), v.pan(0.5, 0..100 * s))
    }
}
