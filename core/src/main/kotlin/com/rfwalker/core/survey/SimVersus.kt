package com.rfwalker.core.survey

import kotlin.math.abs

/** Share of paired moments where each SIM was better, or they tied. The three percentages sum to 100. */
data class SimVersusResult(val pairs: Int, val sim1BetterPct: Double, val sim2BetterPct: Double, val tiePct: Double)

object SimVersus {
    /** A SIM1 point pairs with the nearest SIM2 point no more than this far away. */
    const val PAIR_WINDOW_NS = 2_000_000_000L

    /**
     * Better = higher RAT tier, else primary value higher by more than [Ranking.TIE_DB], else a tie. Null when no
     * point pairs up.
     */
    fun of(sim1: List<TimePoint>, sim2: List<TimePoint>): SimVersusResult? {
        val others = sim2.sortedBy { it.tNs }
        var a = 0
        var b = 0
        var tie = 0
        for (p in sim1) {
            val q = others.minByOrNull { abs(it.tNs - p.tNs) } ?: break
            if (abs(q.tNs - p.tNs) > PAIR_WINDOW_NS) continue
            when {
                compare(p, q) > 0 -> a++
                compare(p, q) < 0 -> b++
                else -> tie++
            }
        }
        val n = a + b + tie
        if (n == 0) return null
        return SimVersusResult(n, a * 100.0 / n, b * 100.0 / n, tie * 100.0 / n)
    }

    private fun compare(p: TimePoint, q: TimePoint): Int {
        val tp = RatTier.of(p.rat)
        val tq = RatTier.of(q.rat)
        if (tp != tq) return tp.ordinal.compareTo(tq.ordinal)
        return if (abs(p.value - q.value) > Ranking.TIE_DB) p.value.compareTo(q.value) else 0
    }
}
