package com.rfwalker.app.permissions

import android.Manifest
import android.os.Build

/**
 * What each live screen needs, requested just in time with a one-line rationale.
 * Permissions that do not exist on the running Android version are dropped, so we never ask
 * for something the platform can't grant.
 */
enum class Feature(
    val title: String,
    val rationale: String,
    val needsLocationService: Boolean,
    private val all: List<Pair<String, Int>>, // permission to the first SDK level that has it
) {
    CELLULAR(
        "Cellular",
        "RF Walker reads your SIMs' signal and cell info. Android ties that to phone state and location.",
        needsLocationService = true,
        all = listOf(Manifest.permission.READ_PHONE_STATE to 1, Manifest.permission.ACCESS_FINE_LOCATION to 1),
    ),
    WIFI(
        "Wi-Fi",
        "RF Walker scans nearby Wi-Fi networks. Android only returns scan results with location access.",
        needsLocationService = true,
        all = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION to 1,
            Manifest.permission.NEARBY_WIFI_DEVICES to Build.VERSION_CODES.TIRAMISU,
        ),
    ),
    BLUETOOTH(
        "Bluetooth",
        "RF Walker scans for nearby Bluetooth devices and reads their names. Without the \"never for location\" " +
            "flag, Android also ties Bluetooth scan results to location access.",
        needsLocationService = true,
        all = listOf(
            Manifest.permission.BLUETOOTH_SCAN to Build.VERSION_CODES.S,
            Manifest.permission.BLUETOOTH_CONNECT to Build.VERSION_CODES.S,
            // No neverForLocation on BLUETOOTH_SCAN (beacons stay visible), so location is needed on every version.
            Manifest.permission.ACCESS_FINE_LOCATION to 1,
        ),
    ),
    GNSS(
        "GNSS",
        "RF Walker reads satellite signal strength. Android treats that as location access.",
        needsLocationService = true,
        all = listOf(Manifest.permission.ACCESS_FINE_LOCATION to 1),
    );

    fun permissions(sdk: Int = Build.VERSION.SDK_INT): List<String> {
        return all.filter { (_, since) -> sdk >= since }.map { it.first }
    }
}
