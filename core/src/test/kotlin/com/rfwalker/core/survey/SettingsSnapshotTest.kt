package com.rfwalker.core.survey

import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsSnapshotTest {
    private val json = JsonText.obj("demo" to false, "starredBle" to mapOf("AA:BB:CC:DD:EE:01" to "Demo Tag", "AA:BB:CC:DD:EE:02" to null))

    @Test fun starredNameFound() {
        assertEquals("Demo Tag", SettingsSnapshot.starredBleName(json, "aa:bb:cc:dd:ee:01"))
    }

    @Test fun starredWithoutNameIsNull() {
        assertNull(SettingsSnapshot.starredBleName(json, "AA:BB:CC:DD:EE:02"))
    }

    @Test fun oldOrBrokenSnapshotsGiveNull() {
        assertNull(SettingsSnapshot.starredBleName("""{"demo":false}""", "AA:BB:CC:DD:EE:01"))
        assertNull(SettingsSnapshot.starredBleName("not json", "AA:BB:CC:DD:EE:01"))
        assertNull(SettingsSnapshot.starredBleName(JsonText.obj("starredBle" to listOf("AA:BB:CC:DD:EE:01")), "AA:BB:CC:DD:EE:01"))
    }

    @Test fun thresholdsAbsentIsNull() {
        assertNull(SettingsSnapshot.thresholds(json))
        assertNull(SettingsSnapshot.thresholds("not json"))
    }

    @Test fun thresholdsRoundTrip() {
        val set = ThresholdSet.DEFAULTS.with(ThresholdKey.WIFI_RSSI, Thresholds(-55.0, -67.0, -80.0))
        val snap = JsonText.obj("demo" to false, "thresholds" to set.snapshotMap())
        assertEquals(set, SettingsSnapshot.thresholds(snap))
    }
}
