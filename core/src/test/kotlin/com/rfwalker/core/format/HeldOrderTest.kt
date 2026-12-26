package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

/** Build 20b, F20-6: a table that re-sorts every second must not move rows under a finger. */
class HeldOrderTest {
    private fun order(sorted: List<String>, previous: List<String>, hold: Boolean) =
        HeldOrder.apply(sorted, previous, hold) { it }

    @Test fun notHeldUsesTheNewOrder() {
        assertEquals(listOf("b", "a"), order(listOf("b", "a"), listOf("a", "b"), hold = false))
    }

    @Test fun heldKeepsOldPositionsAppendsNewDropsGone() {
        assertEquals(listOf("a", "b", "d"), order(listOf("d", "b", "a"), listOf("a", "c", "b"), hold = true))
    }

    @Test fun heldWithNoPreviousOrderUsesTheNewOrder() {
        assertEquals(listOf("b", "a"), order(listOf("b", "a"), emptyList(), hold = true))
    }
}
