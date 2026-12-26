package com.rfwalker.core.wifi

import com.rfwalker.core.model.WifiApReading
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** A block of spectrum an AP could be set to. [channel] is the center channel number. */
data class ChannelCandidate(
    val band: WifiBand,
    val channel: Int,
    val widthMhz: Int,
    val centerMhz: Int,
    val dfs: Boolean,
) {
    val span: FreqSpan get() = FreqSpan(centerMhz - widthMhz / 2.0, centerMhz + widthMhz / 2.0)
}

/**
 * Interference seen on a candidate. [interferenceDbm] is null when no AP overlaps it (nothing seen,
 * which is not the same as a measured noise floor).
 */
data class ChannelScore(
    val candidate: ChannelCandidate,
    val interferenceDbm: Double?,
    val apCount: Int,
)

object Congestion {
    private val CH5_CENTERS = mapOf(
        20 to listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 144, 149, 153, 157, 161, 165),
        40 to listOf(38, 46, 54, 62, 102, 110, 118, 126, 134, 142, 151, 159),
        80 to listOf(42, 58, 106, 122, 138, 155),
        160 to listOf(50, 114),
    )
    private const val DFS_LOW_MHZ = 5250.0
    private const val DFS_HIGH_MHZ = 5730.0
    private const val SIX_GHZ_LOW_EDGE_MHZ = 5945
    private const val SIX_GHZ_HIGH_EDGE_MHZ = 7125

    /** Candidates for [band] at [widthMhz]. 2.4 GHz is always 1, 6, 11 at 20 MHz. 6 GHz 20 MHz is PSC only. */
    fun candidates(band: WifiBand, widthMhz: Int): List<ChannelCandidate> = when (band) {
        WifiBand.GHZ_2_4 -> listOf(1, 6, 11).map {
            ChannelCandidate(band, it, 20, WifiChannels.freqOf(band, it), false)
        }
        WifiBand.GHZ_5 -> (CH5_CENTERS[widthMhz] ?: emptyList()).map { ch ->
            val center = WifiChannels.freqOf(band, ch)
            val low = center - widthMhz / 2.0
            val high = center + widthMhz / 2.0
            ChannelCandidate(band, ch, widthMhz, center, low < DFS_HIGH_MHZ && high > DFS_LOW_MHZ)
        }
        WifiBand.GHZ_6 -> if (widthMhz !in setOf(20, 40, 80, 160)) emptyList() else
            generateSequence(SIX_GHZ_LOW_EDGE_MHZ) { it + widthMhz }
                .takeWhile { it + widthMhz <= SIX_GHZ_HIGH_EDGE_MHZ }
                .map { it + widthMhz / 2 }
                .map { center -> ChannelCandidate(band, (center - 5950) / 5, widthMhz, center, false) }
                .filter { widthMhz != 20 || (it.channel - 5) % 16 == 0 }
                .toList()
    }

    /**
     * Interference per candidate: `10*log10(sum of 10^(rssi/10) * fraction)` over every AP that overlaps it,
     * where fraction is the share of that AP's occupied width that falls inside the candidate.
     * APs whose SSID is in [mineSsids] are excluded. Result order follows [candidates].
     */
    fun score(
        aps: List<WifiApReading>,
        candidates: List<ChannelCandidate>,
        mineSsids: Set<String> = emptySet(),
    ): List<ChannelScore> {
        val others = aps.filter { it.ssid == null || it.ssid !in mineSsids }
        val spans = others.map { WifiChannels.occupiedSpans(it) }
        return candidates.map { c ->
            var mw = 0.0
            var count = 0
            others.forEachIndexed { i, ap ->
                val apSpans = spans[i]
                val total = apSpans.sumOf { it.widthMhz }
                val overlap = apSpans.sumOf { it.overlapMhz(c.span) }
                if (overlap > 0.0 && total > 0.0) {
                    mw += 10.0.pow(ap.rssiDbm.value / 10.0) * (overlap / total)
                    count++
                }
            }
            ChannelScore(c, if (count == 0) null else 10.0 * log10(mw), count)
        }
    }

    /**
     * Best candidates first: nothing seen, then lowest interference (compared at 0.1 dB), ties by fewer APs,
     * then non-DFS before DFS, then by channel number so the order is stable.
     */
    fun rank(scores: List<ChannelScore>): List<ChannelScore> =
        scores.sortedWith(
            compareBy<ChannelScore> { it.interferenceDbm != null }
                .thenBy { it.interferenceDbm?.let { v -> (v * 10).roundToInt() } ?: 0 }
                .thenBy { it.apCount }
                .thenBy { it.candidate.dfs } // equal otherwise: prefer a channel that radar cannot evict
                .thenBy { it.candidate.channel },
        )

    /** Top [n] recommendations for one band and width. */
    fun recommend(
        aps: List<WifiApReading>,
        band: WifiBand,
        widthMhz: Int,
        mineSsids: Set<String> = emptySet(),
        n: Int = 3,
    ): List<ChannelScore> {
        val inBand = aps.filter { WifiChannels.bandOf(it.freqMhz.value.toInt()) == band }
        return rank(score(inBand, candidates(band, widthMhz), mineSsids)).take(n)
    }
}
