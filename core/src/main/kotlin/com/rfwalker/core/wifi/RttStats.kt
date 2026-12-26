package com.rfwalker.core.wifi

import com.rfwalker.core.model.RttResult
import com.rfwalker.core.model.WifiApReading
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Summary of the last [RttStats.WINDOW] RTT results for one AP. [samples] counts every result in the window,
 * [successes] only the successful ones. [medianMm] and [spreadMm] (interquartile range, the middle half of the
 * distances) are derived from successful results only; [spreadMm] needs at least two.
 */
data class RttSummary(
    val samples: Int,
    val successes: Int,
    val medianMm: Int?,
    val spreadMm: Int?,
    val latest: RttResult?,
)

object RttStats {
    const val WINDOW = 20

    fun summarize(results: List<RttResult>, window: Int = WINDOW): RttSummary {
        val recent = results.takeLast(window)
        val d = recent.filter { it.status == RttResult.STATUS_SUCCESS }.mapNotNull { it.distanceMm }.sorted()
        return RttSummary(
            samples = recent.size,
            successes = d.size,
            medianMm = if (d.isEmpty()) null else quantile(d, 0.5).roundToInt(),
            spreadMm = if (d.size < 2) null else (quantile(d, 0.75) - quantile(d, 0.25)).roundToInt(),
            latest = recent.lastOrNull(),
        )
    }

    /** Linear interpolation between closest ranks; [sorted] is not empty. */
    private fun quantile(sorted: List<Int>, q: Double): Double {
        val pos = q * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
    }

    /** BSSIDs to range: 802.11mc or 802.11az responders, strongest first, at most [maxPeers] (the platform limit). */
    fun pickTargets(aps: List<WifiApReading>, maxPeers: Int): List<String> =
        aps.filter { it.is80211mcResponder || it.is80211azResponder }
            .sortedByDescending { it.rssiDbm.value }
            .take(maxPeers.coerceAtLeast(0))
            .map { it.bssid }

    fun statusLabel(code: Int): String = when (code) {
        RttResult.STATUS_SUCCESS -> "ok"
        RttResult.STATUS_FAIL -> "failed"
        RttResult.STATUS_NO_80211MC -> "AP does not answer 802.11mc"
        else -> "status $code"
    }

    /** `RangingResultCallback.STATUS_CODE_*`: why a whole ranging request failed. */
    fun failureLabel(code: Int): String = when (code) {
        1 -> "failed"
        2 -> "Wi-Fi RTT is not available now"
        else -> "code $code"
    }

    fun metres(mm: Int): String = String.format(Locale.ROOT, "%.2f m", mm / 1000.0)
}
