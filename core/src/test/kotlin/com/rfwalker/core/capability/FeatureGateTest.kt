package com.rfwalker.core.capability

import com.rfwalker.core.capability.ProbeKeys as K
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureGateTest {
    private fun gate(answers: Map<String, ProbeValue>, overrides: Map<Feature, Override> = emptyMap()) =
        FeatureGate(CapabilityRules.decide(answers), overrides)

    private val rttCut = mapOf(K.PM_WIFI to ProbeValue.Bool(true), K.PM_WIFI_RTT to ProbeValue.Bool(false))
    private val gnssCut = mapOf(K.PM_LOCATION_GPS to ProbeValue.Bool(false), K.GNSS_MEASUREMENTS to ProbeValue.Bool(true))

    @Test fun autoFollowsDecision() {
        val g = gate(rttCut)
        assertEquals(FeatureState.CUT, g.state(Feature.WIFI_RTT))
        assertFalse(g.isOn(Feature.WIFI_RTT))
        assertEquals(FeatureState.ON, g.state(Feature.WIFI))
        assertTrue(g.why(Feature.WIFI_RTT), "FEATURE_WIFI_RTT" in g.why(Feature.WIFI_RTT))
    }

    @Test fun overrideOnBeatsCut() {
        val g = gate(rttCut, mapOf(Feature.WIFI_RTT to Override.ON))
        assertEquals(FeatureState.FORCED_ON, g.state(Feature.WIFI_RTT))
        assertTrue(g.isOn(Feature.WIFI_RTT))
    }

    @Test fun overrideOffBeatsSupported() {
        val g = gate(mapOf(K.PM_WIFI to ProbeValue.Bool(true), K.PM_WIFI_DIRECT to ProbeValue.Bool(true)), mapOf(Feature.WIFI_DIRECT to Override.OFF))
        assertEquals(FeatureState.FORCED_OFF, g.state(Feature.WIFI_DIRECT))
        assertFalse(g.isOn(Feature.WIFI_DIRECT))
    }

    @Test fun childNeedsParent() {
        val g = gate(gnssCut, mapOf(Feature.GNSS_MEASUREMENTS to Override.ON))
        assertEquals(FeatureState.NEEDS_PARENT, g.state(Feature.GNSS_MEASUREMENTS))
        assertFalse(g.isOn(Feature.GNSS_MEASUREMENTS))
        assertTrue(g.why(Feature.GNSS_MEASUREMENTS), "needs GNSS" in g.why(Feature.GNSS_MEASUREMENTS))
    }

    @Test fun parentForcedOnLetsChildFollowItsOwnDecision() {
        val g = gate(gnssCut, mapOf(Feature.GNSS to Override.ON))
        assertTrue(g.isOn(Feature.GNSS))
        assertTrue(g.isOn(Feature.GNSS_MEASUREMENTS))
    }

    @Test fun notCheckableIsOn() {
        val g = gate(emptyMap())
        assertEquals(FeatureState.NOT_CHECKED, g.state(Feature.WIFI_RTT))
        assertTrue(g.isOn(Feature.WIFI_RTT))
    }

    @Test fun infoNeverInCut() {
        val g = gate(mapOf(K.PM_WIFI_AWARE to ProbeValue.Bool(false), K.PM_WIFI_RTT to ProbeValue.Bool(false)))
        assertFalse(Feature.WIFI_AWARE in g.cut())
        assertTrue(Feature.WIFI_RTT in g.cut())
    }

    @Test fun demoTurnsAllOn() {
        val g = gate(gnssCut + rttCut, mapOf(Feature.WIFI_DIRECT to Override.OFF)).withDemo(true)
        assertTrue(Feature.entries.all { g.isOn(it) })
        assertTrue(g.cut().isEmpty())
    }

    @Test fun demoOffKeepsCuts() = assertFalse(gate(rttCut).withDemo(false).isOn(Feature.WIFI_RTT))

    @Test fun allOnHasNoCuts() {
        assertTrue(FeatureGate.ALL_ON.cut().isEmpty())
        assertTrue(Feature.entries.all { FeatureGate.ALL_ON.isOn(it) })
    }
}
