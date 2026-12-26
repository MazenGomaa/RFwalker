package com.rfwalker.core.survey

import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Statistics of one (session, target, metric). Values are in the metric's own unit (dBm, dB, dB-Hz, count). Every
 * field except [n] is null when there are no values; [stdev] needs at least 2.
 */
data class StatSummary(
    val n: Int,
    val median: Double?,
    val mean: Double?,
    val min: Double?,
    val max: Double?,
    val p10: Double?,
    val p90: Double?,
    val stdev: Double?,
) {
    /** Fewer than [SurveyStats.MIN_N] values: shown as "insufficient data" and never ranked. */
    val insufficient: Boolean get() = n < SurveyStats.MIN_N
}

object SurveyStats {
    const val MIN_N = 3

    /**
     * Averages are plain arithmetic on the dB values (dB domain), as the spec asks; no conversion to milliwatts.
     * NaN and infinite inputs are dropped. Percentiles use linear interpolation, stdev is the sample (n - 1) one.
     */
    fun of(values: List<Double>): StatSummary {
        val v = values.filter { it.isFinite() }.sorted()
        val n = v.size
        if (n == 0) return StatSummary(0, null, null, null, null, null, null, null)
        val mean = v.sum() / n
        val stdev = if (n < 2) null else sqrt(v.sumOf { (it - mean) * (it - mean) } / (n - 1))
        return StatSummary(
            n = n,
            median = percentile(v, 0.5),
            mean = mean,
            min = v.first(),
            max = v.last(),
            p10 = percentile(v, 0.1),
            p90 = percentile(v, 0.9),
            stdev = stdev,
        )
    }

    /** [sorted] ascending and non-empty; [p] in 0..1. Rank = p × (n − 1), linear between the two closest ranks. */
    fun percentile(sorted: List<Double>, p: Double): Double {
        require(sorted.isNotEmpty()) { "percentile of an empty list" }
        require(p in 0.0..1.0) { "p must be in 0..1, was $p" }
        val rank = p * (sorted.size - 1)
        val lo = floor(rank).toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (rank - lo)
    }
}
