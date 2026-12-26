package com.rfwalker.core.capability

import com.rfwalker.core.capability.ProbeKeys as K
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityRulesTest {
    private fun decide(vararg a: Pair<String, ProbeValue>) = CapabilityRules.decide(mapOf(*a))
    private val t = ProbeValue.Bool(true)
    private val f = ProbeValue.Bool(false)

    @Test fun rttTrueIsSupported() {
        val d = decide(K.PM_WIFI_RTT to t).getValue(Feature.WIFI_RTT)
        assertEquals(true, d.supported)
        assertTrue(K.PM_WIFI_RTT in d.keys)
    }

    @Test fun rttFalseIsCut() = assertEquals(false, decide(K.PM_WIFI_RTT to f).getValue(Feature.WIFI_RTT).supported)

    @Test fun missingKeyIsNotCheckable() = assertNull(decide().getValue(Feature.WIFI_RTT).supported)

    @Test fun threwIsNotCheckable() {
        val d = decide(K.PM_WIFI_RTT to ProbeValue.Threw("boom")).getValue(Feature.WIFI_RTT)
        assertNull(d.supported)
        assertTrue(d.reason, "boom" in d.reason)
    }

    @Test fun bluetoothOffIsNotCheckable() {
        val d = decide(K.BT_EXTENDED_ADV to ProbeValue.NotCheckable("Bluetooth was off")).getValue(Feature.BLE_EXTENDED_SCAN)
        assertNull(d.supported)
        assertEquals("not checked: Bluetooth was off", d.reason)
    }

    @Test fun bluetoothTabNeedsEitherFeature() {
        assertEquals(true, decide(K.PM_BLUETOOTH_LE to t, K.PM_BLUETOOTH to f).getValue(Feature.BLUETOOTH).supported)
        assertEquals(false, decide(K.PM_BLUETOOTH_LE to f, K.PM_BLUETOOTH to f).getValue(Feature.BLUETOOTH).supported)
        assertNull(decide(K.PM_BLUETOOTH_LE to f).getValue(Feature.BLUETOOTH).supported)
    }

    @Test fun leAudioOnlyTen() {
        assertEquals(true, decide(K.BT_LE_AUDIO to ProbeValue.Num(10)).getValue(Feature.BLE_LE_AUDIO).supported)
        assertEquals(false, decide(K.BT_LE_AUDIO to ProbeValue.Num(11)).getValue(Feature.BLE_LE_AUDIO).supported)
    }

    @Test fun leAudioReasonNamesTheStatusCode() {
        assertEquals(
            "BluetoothAdapter.isLeAudioSupported() = 10 (FEATURE_SUPPORTED)",
            decide(K.BT_LE_AUDIO to ProbeValue.Num(10)).getValue(Feature.BLE_LE_AUDIO).reason,
        )
        assertEquals(
            "BluetoothAdapter.isLeAudioSupported() = 11 (FEATURE_NOT_SUPPORTED)",
            decide(K.BT_LE_AUDIO to ProbeValue.Num(11)).getValue(Feature.BLE_LE_AUDIO).reason,
        )
    }

    /** An error code (e.g. 1 = Bluetooth not enabled) is not an answer about the feature: never cut on it. */
    @Test fun leAudioErrorCodeIsNotCheckable() {
        val d = decide(K.BT_LE_AUDIO to ProbeValue.Num(1)).getValue(Feature.BLE_LE_AUDIO)
        assertNull(d.supported)
        assertEquals("not checked: BluetoothAdapter.isLeAudioSupported() = 1 (ERROR_BLUETOOTH_NOT_ENABLED)", d.reason)
        assertNull(decide(K.BT_LE_AUDIO to ProbeValue.Num(30)).getValue(Feature.BLE_LE_AUDIO).supported)
        assertNull(decide(K.BT_LE_AUDIO to ProbeValue.Num(99)).getValue(Feature.BLE_LE_AUDIO).supported)
    }

    @Test fun cellularUsesRadioAccessOnNewSdk() {
        assertEquals(
            false,
            decide(K.SDK to ProbeValue.Num(34), K.PM_TELEPHONY_RADIO_ACCESS to f, K.PM_TELEPHONY to t)
                .getValue(Feature.CELLULAR).supported,
        )
        assertEquals(
            true,
            decide(K.SDK to ProbeValue.Num(30), K.PM_TELEPHONY to t).getValue(Feature.CELLULAR).supported,
        )
    }

    @Test fun dualSimFromModemCount() {
        assertEquals(true, decide(K.TM_SUPPORTED_MODEMS to ProbeValue.Num(2)).getValue(Feature.DUAL_SIM).supported)
        assertEquals(false, decide(K.TM_SUPPORTED_MODEMS to ProbeValue.Num(1)).getValue(Feature.DUAL_SIM).supported)
    }

    @Test fun everyFeatureHasADecision() {
        val d = decide()
        assertEquals(Feature.entries.toSet(), d.keys)
        assertTrue(d.values.all { it.supported == null })
    }
}
