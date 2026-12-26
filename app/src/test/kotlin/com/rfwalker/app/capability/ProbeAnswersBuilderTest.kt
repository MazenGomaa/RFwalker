package com.rfwalker.app.capability

import com.rfwalker.core.capability.ProbeKeys as K
import com.rfwalker.core.capability.ProbeValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeAnswersBuilderTest {
    @Test fun belowMinSdkIsNotCheckable() {
        val b = ProbeAnswersBuilder(sdk = 30, bluetoothOn = true)
        b.num(K.BT_LE_AUDIO, 33) { error("must not be called") }
        assertEquals(ProbeValue.NotCheckable("needs Android API 33"), b.answers[K.BT_LE_AUDIO])
    }

    @Test fun securityExceptionIsNotCheckable() {
        val b = ProbeAnswersBuilder(sdk = 34, bluetoothOn = true)
        b.num(K.TM_SUPPORTED_MODEMS, 30) { throw SecurityException("no") }
        assertEquals(ProbeValue.NotCheckable("needs a permission the app does not have"), b.answers[K.TM_SUPPORTED_MODEMS])
    }

    @Test fun otherThrowIsThrew() {
        val b = ProbeAnswersBuilder(sdk = 34, bluetoothOn = true)
        b.bool(K.WM_6GHZ, 30) { throw IllegalStateException("radio gone") }
        val v = b.answers[K.WM_6GHZ]
        assertTrue(v.toString(), v is ProbeValue.Threw && "radio gone" in v.message)
    }

    @Test fun nullAnswerIsNotCheckable() {
        val b = ProbeAnswersBuilder(sdk = 34, bluetoothOn = true)
        b.bool(K.GNSS_MEASUREMENTS, 31) { null }
        assertEquals(ProbeValue.NotCheckable("no answer"), b.answers[K.GNSS_MEASUREMENTS])
    }

    @Test fun btKeysNotCheckableWhenAdapterOff() {
        val b = ProbeAnswersBuilder(sdk = 34, bluetoothOn = false)
        b.bool(K.BT_CODED_PHY, 26) { false }
        b.num(K.BT_ADAPTER_STATE, 1) { 10 }
        b.bool(K.PM_BLUETOOTH_LE, 1) { true }
        assertEquals(ProbeValue.NotCheckable("Bluetooth was off"), b.answers[K.BT_CODED_PHY])
        assertEquals(ProbeValue.Num(10), b.answers[K.BT_ADAPTER_STATE])
        assertEquals(ProbeValue.Bool(true), b.answers[K.PM_BLUETOOTH_LE])
    }

    @Test fun valuesKeptRaw() {
        val b = ProbeAnswersBuilder(sdk = 34, bluetoothOn = true)
        b.text(K.GNSS_HW_MODEL, 28) { "Qualcomm GNSS GEN9 2023" }
        b.bool(K.BT_CODED_PHY, 26) { true }
        assertEquals(ProbeValue.Text("Qualcomm GNSS GEN9 2023"), b.answers[K.GNSS_HW_MODEL])
        assertEquals(ProbeValue.Bool(true), b.answers[K.BT_CODED_PHY])
    }
}
