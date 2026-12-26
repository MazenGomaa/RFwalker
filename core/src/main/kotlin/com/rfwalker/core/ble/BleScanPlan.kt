package com.rfwalker.core.ble

/**
 * Which addresses the BLE scan should be limited to (05-bluetooth.md, build 20). Null = one unfiltered scan.
 * Filtered to the starred devices only while recording with the screen off or in a low-power recording; with no
 * starred device the scan stays unfiltered (Android may then pause it with the screen off).
 */
object BleScanPlan {
    fun filter(recording: Boolean, screenOn: Boolean, lowPower: Boolean, starred: Set<String>): Set<String>? =
        if (recording && (!screenOn || lowPower) && starred.isNotEmpty()) starred else null
}
