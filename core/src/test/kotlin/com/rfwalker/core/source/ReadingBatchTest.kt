package com.rfwalker.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingBatchTest {
    private object R : Reading

    @Test fun measurementAgeIsReceiveMinusMeasured() {
        val b = ReadingBatch(elapsedNs = 5_000, wallMs = 1, items = listOf(R), measuredElapsedNs = 2_000)
        assertEquals(3_000L, b.measurementAgeNs)
    }

    @Test fun ageIsNullWhenPlatformGaveNoTimestamp() {
        assertNull(ReadingBatch(1, 1, listOf(R)).measurementAgeNs)
    }

    @Test fun ageNeverNegative() {
        val b = ReadingBatch(elapsedNs = 100, wallMs = 1, items = listOf(R), measuredElapsedNs = 500)
        assertEquals(0L, b.measurementAgeNs)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeElapsedRejected() { ReadingBatch(-1, 0, listOf(R)) }

    @Test(expected = IllegalArgumentException::class)
    fun negativeWallRejected() { ReadingBatch(0, -1, listOf(R)) }
}
