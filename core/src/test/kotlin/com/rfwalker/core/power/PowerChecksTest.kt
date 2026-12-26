package com.rfwalker.core.power

import org.junit.Assert.assertEquals
import org.junit.Test

class PowerChecksTest {
    private val fine = PowerInputs(
        ignoringBatteryOptimizations = true, powerSaveOn = false, locationPowerSaveMode = 0,
        locationOn = true, backgroundRestricted = false, samsung = false,
    )

    @Test fun allFine() {
        assertEquals(emptyList<PowerCheck>(), PowerChecks.toCheck(fine))
        assertEquals("All fine", PowerChecks.summary(fine))
    }

    @Test fun eachProblemCounts() {
        assertEquals(listOf(PowerCheck.BATTERY_OPTIMIZATION), PowerChecks.toCheck(fine.copy(ignoringBatteryOptimizations = false)))
        assertEquals(listOf(PowerCheck.POWER_SAVING), PowerChecks.toCheck(fine.copy(powerSaveOn = true)))
        assertEquals(listOf(PowerCheck.LOCATION), PowerChecks.toCheck(fine.copy(locationOn = false)))
        assertEquals(listOf(PowerCheck.BACKGROUND_RESTRICTION), PowerChecks.toCheck(fine.copy(backgroundRestricted = true)))
    }

    @Test fun summaryCounts() {
        val three = fine.copy(ignoringBatteryOptimizations = false, powerSaveOn = true, locationOn = false)
        assertEquals("3 to check", PowerChecks.summary(three))
        assertEquals("1 to check", PowerChecks.summary(fine.copy(locationOn = false)))
    }

    @Test fun samsungTipNeverCounts() {
        assertEquals(emptyList<PowerCheck>(), PowerChecks.toCheck(fine.copy(samsung = true)))
        assertEquals("All fine", PowerChecks.summary(fine.copy(samsung = true)))
    }

    @Test fun locationModeAloneIsNotAProblem() {
        // The mode only matters while Power saving is on; with it off nothing is limited.
        assertEquals(emptyList<PowerCheck>(), PowerChecks.toCheck(fine.copy(locationPowerSaveMode = 1)))
    }
}
