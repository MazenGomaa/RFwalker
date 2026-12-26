package com.rfwalker.core.track

import com.rfwalker.core.ble.BeepRate
import kotlin.math.ceil
import kotlin.math.floor

/** One point of a Track graph: measurement time (elapsed-realtime ns), the raw value and its smoothed value. */
data class TrackSample(val tNs: Long, val raw: Double, val smoothed: Double)

/** How strongly Track smooths: [FAST] follows a change almost at once, [SMOOTH] steadies a noisy value. */
enum class TrackMode(val label: String, val alpha: Double) { FAST("Fast", 0.7), SMOOTH("Smooth", 0.3) }

/**
 * Exponential smoothing (α = [alpha]) plus [historyNs] of history. A value with
 * the same measurement time as the last one is the same measurement repeated, so it is ignored.
 */
class TrackSeries(alpha: Double = 0.3, val historyNs: Long = 120_000_000_000L) {
    var alpha: Double = alpha
        private set
    private val points = ArrayDeque<TrackSample>()

    val latest: TrackSample? get() = points.lastOrNull()

    fun add(tNs: Long, raw: Double) {
        val last = points.lastOrNull()
        if (last != null && tNs == last.tNs) return
        points.addLast(TrackSample(tNs, raw, smooth(last, raw)))
        trim(tNs)
    }

    /** Changes the smoothing and recomputes the kept history from its raw values. */
    fun setAlpha(alpha: Double) {
        this.alpha = alpha
        var last: TrackSample? = null
        for (i in points.indices) {
            val p = points[i]
            last = p.copy(smoothed = smooth(last, p.raw))
            points[i] = last
        }
    }

    private fun smooth(last: TrackSample?, raw: Double) =
        if (last == null) raw else alpha * raw + (1 - alpha) * last.smoothed

    fun samples(nowNs: Long): List<TrackSample> {
        trim(nowNs)
        return points.toList()
    }

    fun clear() = points.clear()

    private fun trim(nowNs: Long) {
        while (points.isNotEmpty() && points.first().tNs < nowNs - historyNs) points.removeFirst()
    }
}

/** Graph axis and beep range per target kind. */
object TrackRange {
    fun of(t: TrackTarget): ClosedFloatingPointRange<Double> = when (t) {
        is TrackTarget.Ble, is TrackTarget.WifiAp -> -100.0..-30.0
        is TrackTarget.Cell -> -125.0..-60.0
        is TrackTarget.GnssSat -> 15.0..50.0
    }

    /** [base] grown in steps of 10 to hold every value, so no point is drawn outside the labelled axis (build 20b). */
    fun fit(base: ClosedFloatingPointRange<Double>, values: List<Double>): ClosedFloatingPointRange<Double> {
        if (values.isEmpty()) return base
        val lo = minOf(base.start, floor(values.min() / 10) * 10)
        val hi = maxOf(base.endInclusive, ceil(values.max() / 10) * 10)
        return lo..hi
    }
}

/**
 * When a Wi-Fi scan value (an AP that is not the connected one) counts as stale. Scans come in bursts: Android allows
 * 4 per 2 minutes, so the last gap can be 3 s and the next scan 100 s away. The value is stale after twice the scan
 * gap (at least [WIFI_SCAN_MIN_PERIOD_NS] each), but never before the next scan the throttle allows plus
 * [WIFI_SCAN_GRACE_NS] (build 20b, F20-2).
 */
object TrackStale {
    const val WIFI_SCAN_MIN_PERIOD_NS = 5_000_000_000L
    const val WIFI_SCAN_GRACE_NS = 10_000_000_000L

    fun wifiScanNs(scanGapNs: Long?, measuredNs: Long, nextAllowedNs: Long?): Long {
        val byGap = 2 * maxOf(WIFI_SCAN_MIN_PERIOD_NS, scanGapNs ?: 0L)
        val byThrottle = nextAllowedNs?.let { it - measuredNs + WIFI_SCAN_GRACE_NS } ?: 0L
        return maxOf(byGap, byThrottle)
    }
}

/**
 * Beep interval: 1500 ms at the bottom of [TrackRange], 100 ms at the top, linear between. BLE keeps [BeepRate]
 * (−100..−40 dBm) so Bluetooth beeps exactly as before.
 */
object TrackBeep {
    fun intervalMs(t: TrackTarget, value: Double): Long {
        if (t is TrackTarget.Ble) return BeepRate.intervalMs(value)
        val r = TrackRange.of(t)
        val f = ((value - r.start) / (r.endInclusive - r.start)).coerceIn(0.0, 1.0)
        return (BeepRate.SLOWEST_MS - f * (BeepRate.SLOWEST_MS - BeepRate.FASTEST_MS)).toLong()
    }
}
