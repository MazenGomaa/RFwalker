package com.rfwalker.core.survey

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionEndTest {
    @Test fun againNameIncrements() {
        assertEquals("A 2", againName("A", emptySet()))
        assertEquals("A 3", againName("A 2", emptySet()))
        assertEquals("A 3", againName("A", setOf("A 2")))
        assertEquals("Kitchen 2", againName("Kitchen", setOf("Kitchen")))
    }

    @Test fun againNameKeepsNamesThatOnlyEndInDigits() {
        assertEquals("Room101 2", againName("Room101", emptySet()))
    }

    @Test fun defaultNameFormat() {
        assertEquals("Log 14:05", defaultSessionName(SessionKind.LOG, LocalTime.of(14, 5)))
        assertEquals("Timed 09:07", defaultSessionName(SessionKind.TIMED, LocalTime.of(9, 7, 59)))
    }

    @Test fun endReasonNamesAreStable() {
        assertEquals(listOf("STOPPED", "TIMED_DONE", "INTERRUPTED"), EndReason.entries.map { it.name })
    }
}
