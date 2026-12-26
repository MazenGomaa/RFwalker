package com.rfwalker.core.survey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SurveyStatsTest {
    @Test fun fiveValues() {
        val s = SurveyStats.of(listOf(-90.0, -80.0, -100.0, -85.0, -95.0))
        assertEquals(5, s.n)
        assertEquals(-90.0, s.median!!, 1e-9)
        assertEquals(-90.0, s.mean!!, 1e-9)
        assertEquals(-100.0, s.min!!, 1e-9)
        assertEquals(-80.0, s.max!!, 1e-9)
        assertEquals(-98.0, s.p10!!, 1e-9)
        assertEquals(-82.0, s.p90!!, 1e-9)
        assertEquals(7.9057, s.stdev!!, 1e-4)
        assertFalse(s.insufficient)
    }

    @Test fun percentileLinear() {
        val v = listOf(1.0, 2.0, 3.0, 4.0)
        assertEquals(2.5, SurveyStats.percentile(v, 0.5), 1e-9)
        assertEquals(1.0, SurveyStats.percentile(v, 0.0), 1e-9)
        assertEquals(4.0, SurveyStats.percentile(v, 1.0), 1e-9)
    }

    @Test fun emptyIsInsufficient() {
        val s = SurveyStats.of(emptyList())
        assertEquals(0, s.n)
        listOf(s.median, s.mean, s.min, s.max, s.p10, s.p90, s.stdev).forEach { assertNull(it) }
        assertTrue(s.insufficient)
    }

    @Test fun oneValue() {
        val s = SurveyStats.of(listOf(-70.0))
        assertEquals(1, s.n)
        listOf(s.median, s.mean, s.min, s.max, s.p10, s.p90).forEach { assertEquals(-70.0, it!!, 1e-9) }
        assertNull(s.stdev)
        assertTrue(s.insufficient)
    }

    @Test fun twoValuesInsufficient() {
        val s = SurveyStats.of(listOf(-70.0, -72.0))
        assertEquals(2, s.n)
        assertTrue(s.insufficient)
        assertEquals(-71.0, s.median!!, 1e-9)
    }

    @Test fun threeValuesSufficient() {
        val s = SurveyStats.of(listOf(-70.0, -72.0, -74.0))
        assertEquals(3, s.n)
        assertFalse(s.insufficient)
        assertEquals(2.0, s.stdev!!, 1e-9)
    }

    @Test fun nanAndInfinityDropped() {
        val s = SurveyStats.of(listOf(-80.0, Double.NaN, Double.POSITIVE_INFINITY, -82.0, -84.0))
        assertEquals(3, s.n)
        assertEquals(-82.0, s.mean!!, 1e-9)
    }
}
