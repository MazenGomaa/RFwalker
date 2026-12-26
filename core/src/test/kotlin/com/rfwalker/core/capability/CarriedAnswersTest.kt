package com.rfwalker.core.capability

import com.rfwalker.core.capability.ProbeKeys as K
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F22-4: a recheck with Bluetooth off keeps the earlier Bluetooth answers, marked with the check they came from. */
class CarriedAnswersTest {
    private val btOff = ProbeValue.NotCheckable(CapabilityReport.BLUETOOTH_OFF)

    private fun report(wallMs: Long, vararg a: Pair<String, ProbeValue>, sdk: Int = 33, carried: Map<String, Long> = emptyMap()) =
        CapabilityReport(CapabilityReport.SCHEMA, wallMs, "0.0.1 (1)", sdk, "samsung SM-M325F", a.toMap(), carried)

    @Test fun keepsBluetoothAnswersWhenOff() {
        val old = report(100, K.BT_CODED_PHY to ProbeValue.Bool(false), K.BT_EXTENDED_ADV to ProbeValue.Bool(true))
        val new = report(200, K.BT_CODED_PHY to btOff, K.BT_EXTENDED_ADV to btOff, K.PM_WIFI to ProbeValue.Bool(true))
        val m = new.keepingBluetoothAnswersFrom(old)
        assertEquals(ProbeValue.Bool(false), m.answers[K.BT_CODED_PHY])
        assertEquals(ProbeValue.Bool(true), m.answers[K.BT_EXTENDED_ADV])
        assertEquals(mapOf(K.BT_CODED_PHY to 100L, K.BT_EXTENDED_ADV to 100L), m.carriedFromMs)
        assertEquals(200L, m.wallMs)
        assertEquals(ProbeValue.Bool(true), m.answers[K.PM_WIFI])
    }

    @Test fun doesNotCarryOtherUnknowns() {
        val old = report(100, K.BT_LE_AUDIO to ProbeValue.Num(11))
        val new = report(200, K.BT_LE_AUDIO to ProbeValue.NotCheckable("no answer"))
        val m = new.keepingBluetoothAnswersFrom(old)
        assertEquals(ProbeValue.NotCheckable("no answer"), m.answers[K.BT_LE_AUDIO])
        assertTrue(m.carriedFromMs.isEmpty())
    }

    @Test fun doesNotCarryAnUnknownOldAnswer() {
        val old = report(100, K.BT_CODED_PHY to btOff)
        val m = report(200, K.BT_CODED_PHY to btOff).keepingBluetoothAnswersFrom(old)
        assertEquals(btOff, m.answers[K.BT_CODED_PHY])
        assertTrue(m.carriedFromMs.isEmpty())
    }

    @Test fun carriedKeepsTheOriginalDate() {
        val old = report(150, K.BT_CODED_PHY to ProbeValue.Bool(false), carried = mapOf(K.BT_CODED_PHY to 100L))
        val m = report(200, K.BT_CODED_PHY to btOff).keepingBluetoothAnswersFrom(old)
        assertEquals(100L, m.carriedFromMs[K.BT_CODED_PHY])
    }

    @Test fun noCarryWhenAndroidChanged() {
        val old = report(100, K.BT_CODED_PHY to ProbeValue.Bool(false), sdk = 33)
        val m = report(200, K.BT_CODED_PHY to btOff, sdk = 34).keepingBluetoothAnswersFrom(old)
        assertEquals(btOff, m.answers[K.BT_CODED_PHY])
        assertTrue(m.carriedFromMs.isEmpty())
    }

    @Test fun noPreviousChangesNothing() {
        val new = report(200, K.BT_CODED_PHY to btOff)
        assertEquals(new, new.keepingBluetoothAnswersFrom(null))
    }

    @Test fun carriedRoundTripsAndOldJsonHasNone() {
        val r = report(200, K.BT_CODED_PHY to ProbeValue.Bool(false), carried = mapOf(K.BT_CODED_PHY to 1_733_256_540_000L))
        assertEquals(r, CapabilityReport.parse(r.toJson()))
        val plain = report(200, K.BT_CODED_PHY to ProbeValue.Bool(false))
        // Nothing carried = the JSON is exactly the old (pre-F22-4) form, which still parses.
        assertTrue("carried" !in plain.toJson())
        assertEquals(emptyMap<String, Long>(), CapabilityReport.parse(plain.toJson())?.carriedFromMs)
    }

    @Test fun carriedFeaturesAreCounted() {
        val r = report(200, K.BT_CODED_PHY to ProbeValue.Bool(false), K.BT_EXTENDED_ADV to ProbeValue.Bool(true),
            carried = mapOf(K.BT_CODED_PHY to 100L, K.BT_EXTENDED_ADV to 100L))
        val d = CapabilityRules.decide(r.answers)
        assertEquals(setOf(Feature.BLE_CODED_PHY, Feature.BLE_EXTENDED_SCAN), CapabilitySummary.carried(d, r.carriedFromMs).keys)
        assertNull(CapabilitySummary.carried(d, emptyMap())[Feature.BLE_CODED_PHY])
    }
}
