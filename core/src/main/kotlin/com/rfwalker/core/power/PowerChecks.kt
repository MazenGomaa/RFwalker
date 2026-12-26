package com.rfwalker.core.power

import com.rfwalker.core.format.Plural

/**
 * Phone power state that can stop or thin out a long recording (build 23b, Settings > Battery & power). Read by the
 * app from `PowerManager`, `LocationManager` and `ActivityManager`; [locationPowerSaveMode] uses the
 * `PowerSaveNote.MODE_*` codes. [samsung] only decides whether the Samsung tip is shown: it is never a problem.
 */
data class PowerInputs(
    val ignoringBatteryOptimizations: Boolean,
    val powerSaveOn: Boolean,
    val locationPowerSaveMode: Int,
    val locationOn: Boolean,
    val backgroundRestricted: Boolean,
    val samsung: Boolean,
)

enum class PowerCheck { BATTERY_OPTIMIZATION, POWER_SAVING, LOCATION, BACKGROUND_RESTRICTION }

object PowerChecks {
    /** The items the owner should look at, in screen order. */
    fun toCheck(i: PowerInputs): List<PowerCheck> = buildList {
        if (!i.ignoringBatteryOptimizations) add(PowerCheck.BATTERY_OPTIMIZATION)
        if (i.powerSaveOn) add(PowerCheck.POWER_SAVING)
        if (!i.locationOn) add(PowerCheck.LOCATION)
        if (i.backgroundRestricted) add(PowerCheck.BACKGROUND_RESTRICTION)
    }

    /** The Settings row summary: "All fine" or "N to check". */
    fun summary(i: PowerInputs): String {
        val n = toCheck(i).size
        return if (n == 0) "All fine" else Plural.of(n, "to check", "to check")
    }
}
