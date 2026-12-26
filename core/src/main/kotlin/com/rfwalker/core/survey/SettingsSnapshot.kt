package com.rfwalker.core.survey

import com.rfwalker.core.format.JsonText
import com.rfwalker.core.quality.ThresholdSet

/** Reads values back from a session's settings snapshot (`session.settingsSnapshotJson`). */
object SettingsSnapshot {
    /**
     * The name a BLE device had when it was starred, from the snapshot's `starredBle` object (address → name, build 20).
     * Null when the device has no saved name or the snapshot predates build 20.
     */
    fun starredBleName(json: String, address: String): String? {
        val stars = JsonText.parseObject(json)?.get("starredBle") as? Map<*, *> ?: return null
        return stars.entries.firstOrNull { (it.key as? String)?.equals(address, ignoreCase = true) == true }?.value as? String
    }

    /** The quality thresholds in force when the session started (build 23a); null for older sessions or broken JSON. */
    fun thresholds(json: String): ThresholdSet? {
        val map = JsonText.parseObject(json)?.get("thresholds") as? Map<*, *> ?: return null
        return ThresholdSet.parse(JsonText.value(map))
    }
}
