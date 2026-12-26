package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat

/** One stored `reading` row as the timeline needs it. [measuredElapsedNs] is null for rows written before build 18b. */
data class TimelineRow(val targetKey: String, val metric: String, val elapsedNs: Long, val measuredElapsedNs: Long?, val value: Double)

/** One plotted value. [rat] is null for Wi-Fi. */
data class TimePoint(val tNs: Long, val value: Double, val rat: Rat?)

/** A line per target; each segment is drawn as one line, and nothing is drawn between segments. */
data class TimelineSeries(val targetKey: String, val segments: List<List<TimePoint>>)

/** A run of one RAT (null = no service) for the RAT band under the chart. */
data class RatSpan(val startNs: Long, val endNs: Long, val rat: Rat?)

object Timeline {
    /** No line across a gap longer than this between two measurements (Wi-Fi), and the RAT band's gap limit. */
    const val MAX_GAP_NS = 10_000_000_000L

    /**
     * Cellular lines join points up to this far apart: the S24 re-measures the serving cell only every 10-15 s
     * (2026-11-16), so a 10 s limit drew lone dots.
     */
    const val CELL_MAX_GAP_NS = 20_000_000_000L
    private const val SAMPLE_NS = 1_000_000_000L

    private val order = listOf(TargetKey.CellSim(1).text, TargetKey.CellSim(2).text, TargetKey.WifiConnected.text)

    /** Highest BLE RSSI accepted as a value; sessions before build 20b may hold the 127 "not available" sentinel. */
    private const val BLE_MAX_PLAUSIBLE_DBM = 20.0

    private fun isBle(key: String) = TargetKey.parse(key) is TargetKey.Ble

    /**
     * Series for SIM1, SIM2 (primary metric of each row's RAT), the connected Wi-Fi (RSSI) and each starred Bluetooth
     * device (RSSI, by address), in that order; targets with no rows are left out. A point's time is the platform measurement time (the row time for old rows); rows with
     * the same time are one measurement, so only the first is kept. A segment ends at a gap over [CELL_MAX_GAP_NS]
     * (cellular) or [MAX_GAP_NS] (Wi-Fi, Bluetooth), at paused time, and at a RAT change (an NR value and an LTE value
     * are never joined by a line).
     */
    fun series(rows: List<TimelineRow>, paused: List<LongRange>): List<TimelineSeries> {
        val byKey = rows.mapNotNull { r -> pointOf(r)?.let { r.targetKey to it } }.groupBy({ it.first }, { it.second })
        val keys = order + byKey.keys.filter(::isBle).sorted()
        return keys.mapNotNull { key ->
            val pts = byKey[key]?.sortedBy { it.tNs }?.distinctBy { it.tNs } ?: return@mapNotNull null
            val maxGap = if (key == TargetKey.WifiConnected.text || isBle(key)) MAX_GAP_NS else CELL_MAX_GAP_NS
            val segments = mutableListOf<MutableList<TimePoint>>()
            var prev: TimePoint? = null
            for (p in pts) {
                val q = prev
                if (q == null || p.tNs - q.tNs > maxGap || p.rat != q.rat || pausedBetween(q.tNs, p.tNs, paused)) {
                    segments += mutableListOf(p)
                } else {
                    segments.last() += p
                }
                prev = p
            }
            TimelineSeries(key, segments)
        }
    }

    private fun pointOf(r: TimelineRow): TimePoint? {
        val t = r.measuredElapsedNs ?: r.elapsedNs
        val m = SurveyMetric.fromCode(r.metric) ?: return null
        return when {
            r.targetKey == TargetKey.WifiConnected.text && m == SurveyMetric.WIFI_RSSI -> TimePoint(t, r.value, null)
            m == SurveyMetric.BLE_RSSI && isBle(r.targetKey) ->
                if (r.value <= BLE_MAX_PLAUSIBLE_DBM) TimePoint(t, r.value, null) else null
            r.targetKey in order && m.rat != null && SurveyMetric.primaryFor(m.rat) == m -> TimePoint(t, r.value, m.rat)
            else -> null
        }
    }

    /** True when any paused range overlaps the open interval (a, b). */
    private fun pausedBetween(a: Long, b: Long, paused: List<LongRange>): Boolean =
        paused.any { it.first < b && it.last > a }

    /**
     * Runs of the same RAT. A run ends where the next sample starts, or (at a pause, a gap over [MAX_GAP_NS] or the
     * last sample) one sample period after its last sample, cut at the pause start.
     */
    fun ratSpans(samples: List<CellSample>, paused: List<LongRange>): List<RatSpan> {
        val sorted = samples.sortedBy { it.elapsedNs }
        val out = mutableListOf<RatSpan>()
        var i = 0
        while (i < sorted.size) {
            val start = sorted[i]
            var j = i
            var endNs: Long
            while (true) {
                val last = sorted[j].elapsedNs
                val next = sorted.getOrNull(j + 1)
                val joined = next != null && next.elapsedNs - last <= MAX_GAP_NS && !pausedBetween(last, next.elapsedNs, paused)
                if (joined && next!!.rat == start.rat) { j++; continue }
                endNs = if (joined) next!!.elapsedNs else {
                    val pauseStart = paused.filter { it.first >= last }.minOfOrNull { it.first }
                    minOf(last + SAMPLE_NS, pauseStart ?: Long.MAX_VALUE)
                }
                break
            }
            out += RatSpan(start.elapsedNs, endNs, start.rat)
            i = j + 1
        }
        return out
    }

    /**
     * Paused ranges from `pause` / `resume` events (type to elapsed ns, any order). A pause with no resume runs to the
     * end ([Long.MAX_VALUE]); a resume with no pause before it is ignored.
     */
    fun pausedRanges(events: List<Pair<String, Long>>): List<LongRange> {
        val out = ArrayList<LongRange>()
        var start: Long? = null
        for ((type, t) in events.sortedBy { it.second }) {
            when (type) {
                EventType.PAUSE -> if (start == null) start = t
                EventType.RESUME -> start?.let { out += it..t; start = null }
            }
        }
        start?.let { out += it..Long.MAX_VALUE }
        return out
    }

    /** Recorded time from [startNs] to [endNs] without the [paused] ranges (a pause open at the end counts up to it). */
    fun recordedNs(startNs: Long, endNs: Long, paused: List<LongRange>): Long =
        (endNs - startNs - paused.sumOf { (minOf(it.last, endNs) - maxOf(it.first, startNs)).coerceAtLeast(0) }).coerceAtLeast(0)
}

/** The visible time window of the timeline chart. */
data class TimelineViewport(val startNs: Long, val endNs: Long) {
    val spanNs: Long get() = endNs - startNs

    /**
     * Zoom by [factor] (> 1 = in) keeping the time under [focus] (0..1 across the chart) in place. The span stays
     * between [MIN_SPAN_NS] (or the whole bounds when shorter) and the bounds.
     */
    fun zoom(factor: Double, focus: Double, bounds: LongRange): TimelineViewport {
        val total = bounds.last - bounds.first
        val newSpan = (spanNs / factor).toLong().coerceIn(minOf(MIN_SPAN_NS, total), total)
        val f = focus.coerceIn(0.0, 1.0)
        val focusT = startNs + (f * spanNs).toLong()
        return clamp(focusT - (f * newSpan).toLong(), newSpan, bounds)
    }

    /** Move by [deltaFraction] of the visible span (positive = later), kept inside [bounds]. */
    fun pan(deltaFraction: Double, bounds: LongRange): TimelineViewport =
        clamp(startNs + (deltaFraction * spanNs).toLong(), spanNs, bounds)

    private fun clamp(start: Long, span: Long, bounds: LongRange): TimelineViewport {
        val s = start.coerceIn(bounds.first, maxOf(bounds.first, bounds.last - span))
        return TimelineViewport(s, s + span)
    }

    companion object {
        const val MIN_SPAN_NS = 10_000_000_000L
    }
}
