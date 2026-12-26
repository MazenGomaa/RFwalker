package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class ValueTextTest {
    @Test fun shortValueStaysOnOneLine() = assertEquals("LTE · B1", ValueText.stacked("LTE · B1"))

    @Test fun valueWithoutPartsIsUnchanged() {
        val long = "a value that is long but has no separators at all"
        assertEquals(long, ValueText.stacked(long))
    }

    @Test fun longValueStacksItsParts() = assertEquals(
        "UMTS\nregistered\nnot roaming\nvoice, SMS, video\nPLMN 602-01\nreject cause 0",
        ValueText.stacked("UMTS · registered · not roaming · voice, SMS, video · PLMN 602-01 · reject cause 0"),
    )

    @Test fun limitIsInclusive() {
        val v = "x".repeat(ValueText.ONE_LINE_MAX_CHARS - 4) + " · y"
        assertEquals(ValueText.ONE_LINE_MAX_CHARS, v.length)
        assertEquals(v, ValueText.stacked(v))
    }

    @Test fun blankPartsAreDropped() = assertEquals("a long first part\nsecond part", ValueText.stacked("a long first part ·  · second part"))
}
