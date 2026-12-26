package com.rfwalker.core.survey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerSaveNoteTest {
    private val n = PowerSaveNote

    @Test fun noNoteWhenPowerSavingIsOff() {
        for (mode in 0..4) assertNull(n.of(powerSaveOn = false, locationMode = mode, gnssSelected = true))
    }

    @Test fun noNoteWhenGnssIsNotRecorded() {
        for (mode in 0..4) assertNull(n.of(powerSaveOn = true, locationMode = mode, gnssSelected = false))
    }

    @Test fun noNoteWhenPowerSavingLeavesLocationAlone() {
        assertNull(n.of(true, n.MODE_NO_CHANGE, true))
    }

    @Test fun gpsOffWithTheScreenOff() {
        val note = n.of(true, n.MODE_GPS_DISABLED_WHEN_SCREEN_OFF, true)!!
        assertTrue(note.short, "GPS off while the screen is off" in note.short)
        assertTrue(note.long, "Power saving" in note.long)
    }

    @Test fun allLocationOffWithTheScreenOff() {
        val note = n.of(true, n.MODE_ALL_DISABLED_WHEN_SCREEN_OFF, true)!!
        assertTrue(note.short, "location off while the screen is off" in note.short)
    }

    @Test fun foregroundOnlyAndThrottleGetANote() {
        assertNotNull(n.of(true, n.MODE_FOREGROUND_ONLY, true))
        assertNotNull(n.of(true, n.MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF, true))
    }

    @Test fun unknownFutureModeGetsAGeneralNote() {
        val note = n.of(true, 99, true)!!
        assertTrue(note.long, "99" in note.long)
    }

    @Test fun modeCodes() {
        assertEquals(
            listOf(0, 1, 2, 3, 4),
            listOf(
                n.MODE_NO_CHANGE, n.MODE_GPS_DISABLED_WHEN_SCREEN_OFF, n.MODE_ALL_DISABLED_WHEN_SCREEN_OFF,
                n.MODE_FOREGROUND_ONLY, n.MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF,
            ),
        )
    }
}
