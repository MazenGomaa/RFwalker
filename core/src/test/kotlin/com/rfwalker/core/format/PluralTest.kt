package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class PluralTest {
    @Test fun oneIsSingular() {
        assertEquals("1 session", Plural.of(1, "session"))
        assertEquals("1 AP", Plural.of(1, "AP"))
    }

    @Test fun zeroAndManyArePlural() {
        assertEquals("0 sessions", Plural.of(0, "session"))
        assertEquals("2 sessions", Plural.of(2, "session"))
        assertEquals("3 access points", Plural.of(3, "access point"))
    }

    @Test fun customPlural() {
        assertEquals("2 satellites", Plural.of(2, "satellite"))
        assertEquals("2 entries", Plural.of(2, "entry", "entries"))
        assertEquals("1 entry", Plural.of(1, "entry", "entries"))
    }

    @Test fun longOverload() {
        assertEquals("1 reading", Plural.of(1L, "reading"))
        assertEquals("5000000000 readings", Plural.of(5_000_000_000L, "reading"))
    }
}
