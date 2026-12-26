package com.rfwalker.app.ui

import com.rfwalker.core.source.RateSettings
import com.rfwalker.core.source.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreCheckRulesTest {
    private val all = setOf(SourceId.CELLULAR, SourceId.WIFI, SourceId.BLE, SourceId.GNSS)

    @Test fun initialSourcesAllFourFirstTime() {
        assertEquals(all, PreCheckRules.initialSources(null))
        assertEquals(all, PreCheckRules.initialSources(emptySet()))
    }

    @Test fun initialSourcesRemembered() {
        assertEquals(setOf(SourceId.CELLULAR), PreCheckRules.initialSources(setOf(SourceId.CELLULAR)))
        // Only the four recordable sources count.
        assertEquals(setOf(SourceId.WIFI), PreCheckRules.initialSources(setOf(SourceId.WIFI, SourceId.TINYSA)))
    }

    @Test fun cannotStartWithoutSourcesOrName() {
        assertFalse(PreCheckRules.canStart(emptySet(), "Log 14:05", lowPower = false, starred = 0))
        assertFalse(PreCheckRules.canStart(setOf(SourceId.CELLULAR), "   ", lowPower = false, starred = 0))
        assertTrue(PreCheckRules.canStart(setOf(SourceId.CELLULAR), "Kitchen", lowPower = false, starred = 0))
    }

    @Test fun lowPowerNeedsASourceItStillRecords() {
        assertFalse(PreCheckRules.canStart(setOf(SourceId.GNSS, SourceId.BLE), "x", lowPower = true, starred = 0))
        assertTrue(PreCheckRules.canStart(setOf(SourceId.GNSS, SourceId.WIFI), "x", lowPower = true, starred = 0))
        // With starred devices, low power still records Bluetooth.
        assertTrue(PreCheckRules.canStart(setOf(SourceId.GNSS, SourceId.BLE), "x", lowPower = true, starred = 2))
    }

    @Test fun lowPowerNotesWithoutStars() {
        assertEquals(
            listOf("Cellular every 5 s", "Wi-Fi link every 5 s, no scans", "Bluetooth off: no starred devices", "GNSS off"),
            PreCheckRules.lowPowerNotes(true, starred = 0, RateSettings()),
        )
        assertTrue(PreCheckRules.lowPowerNotes(false, starred = 0, RateSettings()).isEmpty())
        assertEquals(setOf(SourceId.BLE, SourceId.GNSS), PreCheckRules.offInLowPower(starred = 0))
    }

    @Test fun lowPowerNotesWithStars() {
        assertEquals("Bluetooth: starred devices only (3)", PreCheckRules.lowPowerNotes(true, starred = 3, RateSettings())[2])
        assertEquals(setOf(SourceId.GNSS), PreCheckRules.offInLowPower(starred = 3))
    }

    @Test fun lowPowerNotesFollowEditedRates() {
        val notes = PreCheckRules.lowPowerNotes(true, starred = 0, RateSettings(cellLowMs = 10_000, linkLowMs = 8_000, lowPowerScans = true))
        assertEquals(listOf("Cellular every 10 s", "Wi-Fi link every 8 s, scans on"), notes.take(2))
    }
}
