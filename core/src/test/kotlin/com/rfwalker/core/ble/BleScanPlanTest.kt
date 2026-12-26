package com.rfwalker.core.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BleScanPlanTest {
    private val stars = setOf("AA:BB:CC:DD:EE:01")

    @Test fun screenOnNormalIsUnfiltered() {
        assertNull(BleScanPlan.filter(recording = true, screenOn = true, lowPower = false, starred = stars))
    }

    @Test fun screenOffWithStarsFiltersToStars() {
        assertEquals(stars, BleScanPlan.filter(recording = true, screenOn = false, lowPower = false, starred = stars))
    }

    @Test fun screenOffWithoutStarsStaysUnfiltered() {
        assertNull(BleScanPlan.filter(recording = true, screenOn = false, lowPower = false, starred = emptySet()))
    }

    @Test fun lowPowerWithStarsFiltersEvenWithScreenOn() {
        assertEquals(stars, BleScanPlan.filter(recording = true, screenOn = true, lowPower = true, starred = stars))
    }

    @Test fun notRecordingIsNeverFiltered() {
        assertNull(BleScanPlan.filter(recording = false, screenOn = false, lowPower = true, starred = stars))
    }
}
