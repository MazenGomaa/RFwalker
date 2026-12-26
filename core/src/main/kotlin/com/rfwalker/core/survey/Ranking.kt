package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import kotlin.math.abs

/** Cellular technology tier for ranking; a higher ordinal is better. NR and LTE share the top tier. */
enum class RatTier {
    NO_SERVICE, GSM, WCDMA, NR_LTE;

    companion object {
        fun of(rat: Rat?): RatTier = when (rat) {
            null -> NO_SERVICE
            Rat.GSM -> GSM
            Rat.UMTS -> WCDMA
            Rat.LTE, Rat.NR -> NR_LTE
        }
    }
}

/**
 * Tier of the most common RAT in a session's RAT share (keys are [Rat] names or [NO_SERVICE_KEY]). Null when the map
 * is empty; a tie between keys goes to the higher tier. Unknown keys are ignored.
 */
fun ratTierOfShare(ratSharePct: Map<String, Double>): RatTier? {
    fun tierOf(key: String): RatTier? =
        if (key == NO_SERVICE_KEY) RatTier.NO_SERVICE else Rat.entries.firstOrNull { it.name == key }?.let { RatTier.of(it) }
    return ratSharePct.mapNotNull { (k, pct) -> tierOf(k)?.let { it to pct } }
        .maxWithOrNull(compareBy<Pair<RatTier, Double>> { it.second }.thenBy { it.first.ordinal })
        ?.first
}

/** One session's value for one target. [tier] is null for non-cellular targets (all tiers equal). */
data class RankInput(val sessionId: Long, val tier: RatTier?, val primary: StatSummary?, val secondaryMedian: Double?)

/** [rank] is null when the session has no primary value for the target or fewer than [SurveyStats.MIN_N] values. */
data class Ranked(val sessionId: Long, val rank: Int?, val insufficient: Boolean)

object Ranking {
    /** Medians within this many dB count as equal and the secondary metric decides. */
    const val TIE_DB = 1.0

    /** > 0 when [a] is better: tier, then median (beyond [TIE_DB]), then secondary median, then p10, else 0. */
    fun compare(a: RankInput, b: RankInput): Int {
        if (a.tier != null && b.tier != null && a.tier != b.tier) return a.tier.ordinal.compareTo(b.tier.ordinal)
        val am = a.primary?.median
        val bm = b.primary?.median
        if (am != null && bm != null && abs(am - bm) > TIE_DB) return am.compareTo(bm)
        val asec = a.secondaryMedian
        val bsec = b.secondaryMedian
        if (asec != null && bsec != null && asec != bsec) return asec.compareTo(bsec)
        val ap = a.primary?.p10
        val bp = b.primary?.p10
        if (ap != null && bp != null && ap != bp) return ap.compareTo(bp)
        return 0
    }

    /**
     * Rank = 1 + number of sessions that strictly beat it (ties share a rank; the 1 dB rule is not transitive, so
     * this is the only definition that stays consistent). Output sorted by rank, unranked last, then input order.
     */
    fun rank(inputs: List<RankInput>): List<Ranked> {
        fun rankable(i: RankInput) = i.primary?.median != null && !i.primary.insufficient
        val ok = inputs.filter(::rankable)
        val out = inputs.map { i ->
            val p = i.primary
            if (!rankable(i)) Ranked(i.sessionId, null, insufficient = p != null && p.median != null && p.insufficient)
            else Ranked(i.sessionId, 1 + ok.count { o -> o !== i && compare(o, i) > 0 }, insufficient = false)
        }
        return out.withIndex()
            .sortedWith(compareBy<IndexedValue<Ranked>> { it.value.rank ?: Int.MAX_VALUE }.thenBy { it.index })
            .map { it.value }
    }
}
