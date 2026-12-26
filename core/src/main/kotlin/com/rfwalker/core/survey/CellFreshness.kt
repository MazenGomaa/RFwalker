package com.rfwalker.core.survey

import com.rfwalker.core.model.SimCellReading

/**
 * When a SIM's cellular values were really measured (build 18b). The recorder writes one row per SIM per second; a
 * value is repeated only while its platform measurement is at most [MAX_AGE_NS] old, and each row keeps that
 * measurement time so a repeated value is never mistaken for a new one.
 */
object CellFreshness {
    const val MAX_AGE_NS = 10_000_000_000L

    /**
     * When the serving cell's values were measured, in elapsed-realtime ns: the newest `measuredElapsedNs` of the
     * registered cells. Neighbours and the SignalStrength timestamp do not count, because the stored values are the
     * serving cell's (S24 2026-11-16: neighbours and SignalStrength update every 2-5 s, the serving cell only every
     * 10-15 s). Only when no registered cell has a time is the SignalStrength timestamp (ms since boot) used. Null
     * when the platform gave no time.
     */
    fun measuredNs(r: SimCellReading): Long? =
        r.cells.filter { it.isRegistered }.mapNotNull { it.measuredElapsedNs }.maxOrNull()
            ?: r.signalTimestampMillis?.let { it * 1_000_000L }

    /** True when [r] was measured at most [MAX_AGE_NS] before [nowNs]; never true without a measurement time. */
    fun isFresh(r: SimCellReading, nowNs: Long): Boolean {
        val m = measuredNs(r) ?: return false
        return nowNs - m <= MAX_AGE_NS
    }
}

/**
 * Spacing of the platform's real measurements: [sampleGaps] over the distinct non-null measurement times (rows are
 * written every second, so their own times would always say 1 s).
 */
fun measurementGaps(measuredNs: List<Long?>, paused: List<LongRange>): GapStats =
    sampleGaps(measuredNs.filterNotNull().distinct(), paused)
