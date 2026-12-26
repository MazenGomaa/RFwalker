package com.rfwalker.core.cellular

import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One paired reading: what the app showed (raw) and what the owner read from the Samsung service menu, both in dBm. */
data class PairedReading(val appDbm: Int, val serviceMenuDbm: Int) {
    /** Service menu minus app. Positive means the app reads weaker than the service menu. */
    val diffDb: Int get() = serviceMenuDbm - appDbm
}

data class CalibrationSummary(
    val count: Int,
    val meanDiffDb: Double,
    val stdDevDb: Double,
    /** Mean difference rounded to whole dB, limited to +-[MAX_OFFSET_DB]. */
    val suggestedOffsetDb: Int,
)

object Calibration {
    const val MAX_OFFSET_DB = 15

    fun summarize(pairs: List<PairedReading>): CalibrationSummary? {
        if (pairs.isEmpty()) return null
        val diffs = pairs.map { it.diffDb.toDouble() }
        val mean = diffs.average()
        val variance = if (diffs.size < 2) 0.0 else diffs.sumOf { (it - mean) * (it - mean) } / (diffs.size - 1)
        return CalibrationSummary(
            pairs.size, mean, sqrt(variance),
            mean.roundToInt().coerceIn(-MAX_OFFSET_DB, MAX_OFFSET_DB),
        )
    }
}
