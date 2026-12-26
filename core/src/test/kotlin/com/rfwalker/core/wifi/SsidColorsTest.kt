package com.rfwalker.core.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SsidColorsTest {
    @Test fun differentSsidsGetDifferentColoursWhileThereAreEnough() {
        val names = (1..14).map { "net$it" }
        val m = SsidColors.assign(names, 14)
        assertEquals(14, m.values.toSet().size)
    }

    @Test fun collidingHashesAreSeparated() {
        // "Aa" and "BB" have the same String.hashCode, so they would share a colour by hash alone.
        assertEquals("Aa".hashCode(), "BB".hashCode())
        val m = SsidColors.assign(listOf("Aa", "BB"), 10)
        assertNotEquals(m["Aa"], m["BB"])
    }

    @Test fun resultDoesNotDependOnOrderOrDuplicates() {
        val a = SsidColors.assign(listOf("x", "y", "z", "y"), 5)
        val b = SsidColors.assign(listOf("z", "x", "y"), 5)
        assertEquals(a, b)
    }

    @Test fun aLoneSsidKeepsItsHashColour() {
        assertEquals(Math.floorMod("Home".hashCode(), 14), SsidColors.assign(listOf("Home"), 14)["Home"])
    }

    @Test fun moreSsidsThanColoursReusesThePalette() {
        val m = SsidColors.assign((1..25).map { "n$it" }, 10)
        assertEquals(25, m.size)
        assertEquals(10, m.values.toSet().size)
    }
}
