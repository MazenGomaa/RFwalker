package com.rfwalker.core.cellular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModeHoldTest {
    @Test fun plusShowsAtOnceAndHoldsThroughShortDrops() {
        val h = ModeHold(5_000)
        assertEquals(ModeLabel.G4, h.apply(ModeLabel.G4, 0))
        assertEquals(ModeLabel.G4_PLUS, h.apply(ModeLabel.G4_PLUS, 1_000))
        assertEquals(ModeLabel.G4_PLUS, h.apply(ModeLabel.G4, 3_000))
        assertEquals(ModeLabel.G4_PLUS, h.apply(ModeLabel.G4, 5_999))
        assertEquals(ModeLabel.G4, h.apply(ModeLabel.G4, 6_000))
    }

    @Test fun eachNewPlusRestartsTheHold() {
        val h = ModeHold(5_000)
        h.apply(ModeLabel.G4_PLUS, 0)
        h.apply(ModeLabel.G4, 2_000)
        h.apply(ModeLabel.G4_PLUS, 4_000)
        assertEquals(ModeLabel.G4_PLUS, h.apply(ModeLabel.G4, 8_000))
        assertEquals(ModeLabel.G4, h.apply(ModeLabel.G4, 9_000))
    }

    @Test fun otherChangesAreImmediateAndClearTheHold() {
        val h = ModeHold(5_000)
        h.apply(ModeLabel.G4_PLUS, 0)
        assertEquals(ModeLabel.NR_NSA, h.apply(ModeLabel.NR_NSA, 1_000))
        assertEquals(ModeLabel.G4, h.apply(ModeLabel.G4, 2_000))
        h.apply(ModeLabel.G4_PLUS, 3_000)
        assertNull(h.apply(null, 3_500))
        assertEquals(ModeLabel.G4, h.apply(ModeLabel.G4, 4_000))
    }
}
