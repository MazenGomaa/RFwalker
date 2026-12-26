package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RankingTest {
    private fun stat(median: Double, p10: Double = median - 5.0, n: Int = 10) =
        StatSummary(n, median, median, p10, median + 5.0, p10, median + 5.0, 1.0)

    private fun input(id: Long, tier: RatTier?, median: Double, sec: Double? = null, p10: Double = median - 5.0, n: Int = 10) =
        RankInput(id, tier, stat(median, p10, n), sec)

    private fun ranks(out: List<Ranked>): Map<Long, Int?> = out.associate { it.sessionId to it.rank }

    @Test fun tierBeatsMedian() {
        val r = Ranking.rank(listOf(input(1, RatTier.WCDMA, -70.0), input(2, RatTier.NR_LTE, -110.0)))
        assertEquals(mapOf(1L to 2, 2L to 1), ranks(r))
        assertEquals(2L, r.first().sessionId)
    }

    @Test fun nrAndLteSameTier() {
        assertEquals(RatTier.NR_LTE, RatTier.of(Rat.NR))
        assertEquals(RatTier.NR_LTE, RatTier.of(Rat.LTE))
        val r = Ranking.rank(listOf(input(1, RatTier.of(Rat.NR), -95.0), input(2, RatTier.of(Rat.LTE), -90.0)))
        assertEquals(mapOf(1L to 2, 2L to 1), ranks(r))
    }

    @Test fun noServiceLast() {
        assertEquals(RatTier.NO_SERVICE, RatTier.of(null))
        assertEquals(RatTier.WCDMA, RatTier.of(Rat.UMTS))
        val r = Ranking.rank(listOf(input(1, RatTier.NO_SERVICE, -60.0), input(2, RatTier.GSM, -100.0)))
        assertEquals(mapOf(1L to 2, 2L to 1), ranks(r))
    }

    @Test fun medianDecidesBeyondOneDb() {
        val r = Ranking.rank(listOf(input(1, RatTier.NR_LTE, -91.5), input(2, RatTier.NR_LTE, -90.0)))
        assertEquals(mapOf(1L to 2, 2L to 1), ranks(r))
    }

    @Test fun withinOneDbSecondaryDecides() {
        val r = Ranking.rank(listOf(input(1, RatTier.NR_LTE, -90.0, sec = -12.0), input(2, RatTier.NR_LTE, -90.8, sec = -8.0)))
        assertEquals(mapOf(1L to 2, 2L to 1), ranks(r))
    }

    @Test fun withinOneDbNoSecondaryThenP10() {
        val r = Ranking.rank(listOf(input(1, RatTier.NR_LTE, -90.0, p10 = -99.0), input(2, RatTier.NR_LTE, -90.0, p10 = -95.0)))
        assertEquals(mapOf(1L to 2, 2L to 1), ranks(r))
    }

    @Test fun fullTieSharesRank() {
        val r = Ranking.rank(listOf(input(1, RatTier.NR_LTE, -90.0), input(2, RatTier.NR_LTE, -90.0), input(3, RatTier.NR_LTE, -100.0)))
        assertEquals(mapOf(1L to 1, 2L to 1, 3L to 3), ranks(r))
        assertEquals(listOf(1L, 2L, 3L), r.map { it.sessionId })
    }

    @Test fun insufficientNotRanked() {
        val r = Ranking.rank(listOf(input(1, RatTier.NR_LTE, -60.0, n = 2), input(2, RatTier.NR_LTE, -100.0)))
        val first = r[0]
        val second = r[1]
        assertEquals(2L, first.sessionId)
        assertEquals(1, first.rank)
        assertEquals(1L, second.sessionId)
        assertNull(second.rank)
        assertTrue(second.insufficient)
    }

    @Test fun missingPrimaryNotRanked() {
        val r = Ranking.rank(listOf(RankInput(1, null, null, null), input(2, RatTier.NR_LTE, -100.0)))
        assertEquals(mapOf(1L to null, 2L to 1), ranks(r))
        assertEquals(2L, r.first().sessionId)
    }

    @Test fun rankIsOnePlusSessionsStrictlyBetter() {
        val p10 = -100.0
        val r = Ranking.rank(listOf(
            input(1, RatTier.NR_LTE, -90.0, p10 = p10),
            input(2, RatTier.NR_LTE, -90.6, p10 = p10),
            input(3, RatTier.NR_LTE, -91.2, p10 = p10),
        ))
        assertEquals(mapOf(1L to 1, 2L to 1, 3L to 2), ranks(r))
    }

    @Test fun nullTierIsEqualForNonCellular() {
        val r = Ranking.rank(listOf(input(1, null, -70.0), input(2, null, -60.0)))
        assertEquals(mapOf(1L to 2, 2L to 1), ranks(r))
    }

    @Test fun ratTierOfShare() {
        assertEquals(RatTier.NR_LTE, ratTierOfShare(mapOf("LTE" to 60.0, "NONE" to 40.0)))
        assertEquals(RatTier.NO_SERVICE, ratTierOfShare(mapOf("NONE" to 100.0)))
        assertNull(ratTierOfShare(emptyMap()))
        assertEquals(RatTier.NR_LTE, ratTierOfShare(mapOf("LTE" to 50.0, "UMTS" to 50.0)))
    }
}
