package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgeTest {
    @Test fun freshAtAndBelowFiveSeconds() {
        assertNull(staleAgeLabel(0))
        assertNull(staleAgeLabel(5_000))
    }

    @Test fun negativeAgeCountsAsFresh() = assertNull(staleAgeLabel(-300))

    @Test fun justOverFiveSecondsShowsSeconds() = assertEquals("5 s ago", staleAgeLabel(5_001))

    @Test fun twelveSeconds() = assertEquals("12 s ago", staleAgeLabel(12_400))

    @Test fun minuteBoundary() {
        assertEquals("59 s ago", staleAgeLabel(59_999))
        assertEquals("1 min ago", staleAgeLabel(60_000))
        assertEquals("2 min ago", staleAgeLabel(125_000))
    }

    @Test fun hours() = assertEquals("1 h ago", staleAgeLabel(3_600_000))
}
