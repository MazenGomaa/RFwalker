package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimVersusTest {
    private val s = 1_000_000_000L
    private fun pts(rat: Rat, vararg v: Double) = v.mapIndexed { i, x -> TimePoint(i * s, x, rat) }

    @Test fun higherTierWins() {
        val r = SimVersus.of(pts(Rat.LTE, -110.0, -110.0), pts(Rat.UMTS, -70.0, -70.0))!!
        assertEquals(2, r.pairs)
        assertEquals(100.0, r.sim1BetterPct, 1e-9)
    }

    @Test fun withinOneDbTie() {
        val r = SimVersus.of(pts(Rat.LTE, -90.0), pts(Rat.LTE, -90.8))!!
        assertEquals(100.0, r.tiePct, 1e-9)
    }

    @Test fun beyondOneDbHigherWins() {
        val r = SimVersus.of(pts(Rat.LTE, -92.0), pts(Rat.NR, -90.0))!!
        assertEquals(100.0, r.sim2BetterPct, 1e-9)
    }

    @Test fun pairsOnlyWithinTwoSeconds() {
        assertNull(SimVersus.of(listOf(TimePoint(0, -90.0, Rat.LTE)), listOf(TimePoint(3 * s, -80.0, Rat.LTE))))
        assertNull(SimVersus.of(emptyList(), pts(Rat.LTE, -90.0)))
    }

    @Test fun nearestPartner() {
        val r = SimVersus.of(
            listOf(TimePoint(0, -90.0, Rat.LTE)),
            listOf(TimePoint(s / 2, -80.0, Rat.LTE), TimePoint(3 * s / 2, -100.0, Rat.LTE)),
        )!!
        assertEquals(1, r.pairs)
        assertEquals(100.0, r.sim2BetterPct, 1e-9)
    }

    @Test fun percentagesSumTo100() {
        val r = SimVersus.of(pts(Rat.LTE, -90.0, -80.0, -95.0), pts(Rat.LTE, -90.5, -90.0, -85.0))!!
        assertEquals(3, r.pairs)
        assertEquals(100.0, r.sim1BetterPct + r.sim2BetterPct + r.tiePct, 1e-9)
    }
}
