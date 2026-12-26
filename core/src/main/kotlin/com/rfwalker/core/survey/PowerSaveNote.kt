package com.rfwalker.core.survey

/**
 * F20b-1 (owner decision 2026-11-17): a note on the Record screen and in the recording notification when the phone's
 * Power saving changes location while the screen is off, so a GNSS gap in the session is known to be platform-made.
 * Inputs are `PowerManager.isPowerSaveMode()` and `PowerManager.getLocationPowerSaveMode()` (API 28); the mode codes
 * mirror the platform `LOCATION_MODE_*` constants (checked in the app's `PlatformConstantsTest`).
 */
object PowerSaveNote {
    const val MODE_NO_CHANGE = 0
    const val MODE_GPS_DISABLED_WHEN_SCREEN_OFF = 1
    const val MODE_ALL_DISABLED_WHEN_SCREEN_OFF = 2
    const val MODE_FOREGROUND_ONLY = 3
    const val MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF = 4

    /** [short] for the notification line, [long] for the Record screen. */
    data class Note(val short: String, val long: String)

    fun of(powerSaveOn: Boolean, locationMode: Int, gnssSelected: Boolean): Note? {
        if (!powerSaveOn || !gnssSelected) return null
        return when (locationMode) {
            MODE_NO_CHANGE -> null
            MODE_GPS_DISABLED_WHEN_SCREEN_OFF -> Note(
                "Power saving: GPS off while the screen is off",
                "Power saving is on: Android turns GPS off while the screen is off, so GNSS records only while the " +
                    "screen is on. Turn Power saving off for a full GNSS record.",
            )
            MODE_ALL_DISABLED_WHEN_SCREEN_OFF -> Note(
                "Power saving: location off while the screen is off",
                "Power saving is on: Android turns location off while the screen is off, so GNSS records only while " +
                    "the screen is on. Turn Power saving off for a full GNSS record.",
            )
            MODE_FOREGROUND_ONLY -> Note(
                "Power saving: location for visible apps only",
                "Power saving is on: Android gives location only to the app on the screen, so GNSS may stop while " +
                    "RF Walker is not on the screen. Turn Power saving off for a full GNSS record.",
            )
            MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF -> Note(
                "Power saving: GPS slowed while the screen is off",
                "Power saving is on: Android slows location updates while the screen is off, so GNSS has fewer " +
                    "values then. Turn Power saving off for a full GNSS record.",
            )
            else -> Note(
                "Power saving may limit GPS",
                "Power saving is on and limits location (mode $locationMode), so GNSS may have gaps. Turn Power " +
                    "saving off for a full GNSS record.",
            )
        }
    }
}
