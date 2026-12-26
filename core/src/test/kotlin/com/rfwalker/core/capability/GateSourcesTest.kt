package com.rfwalker.core.capability

import com.rfwalker.core.capability.ProbeKeys as K
import com.rfwalker.core.source.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GateSourcesTest {
    private fun gate(answers: Map<String, ProbeValue>, overrides: Map<Feature, Override> = emptyMap()) =
        FeatureGate(CapabilityRules.decide(answers), overrides)

    private val four = setOf(SourceId.CELLULAR, SourceId.WIFI, SourceId.BLE, SourceId.GNSS)

    @Test fun allOnGivesFourSources() {
        assertEquals(four, FeatureGate.ALL_ON.allowedSources())
    }

    @Test fun bleScanCutDropsBle() {
        val g = gate(mapOf(K.PM_BLUETOOTH to ProbeValue.Bool(true), K.PM_BLUETOOTH_LE to ProbeValue.Bool(false)))
        assertEquals(four - SourceId.BLE, g.allowedSources())
    }

    @Test fun bluetoothTabCutDropsBle() {
        val g = gate(mapOf(K.PM_BLUETOOTH to ProbeValue.Bool(false), K.PM_BLUETOOTH_LE to ProbeValue.Bool(false)))
        assertEquals(four - SourceId.BLE, g.allowedSources())
    }

    @Test fun gnssCutDropsGnss() {
        val g = gate(mapOf(K.PM_LOCATION_GPS to ProbeValue.Bool(false)))
        assertEquals(four - SourceId.GNSS, g.allowedSources())
    }

    @Test fun forcedOnKeepsSource() {
        val g = gate(mapOf(K.PM_LOCATION_GPS to ProbeValue.Bool(false)), mapOf(Feature.GNSS to Override.ON))
        assertEquals(four, g.allowedSources())
    }

    @Test fun demoKeepsEverySource() {
        val g = gate(mapOf(K.PM_LOCATION_GPS to ProbeValue.Bool(false))).withDemo(true)
        assertEquals(four, g.allowedSources())
    }

    @Test fun sourceFeatureMapping() {
        assertEquals(Feature.BLE_SCAN, sourceFeature(SourceId.BLE))
        assertEquals(Feature.CELLULAR, sourceFeature(SourceId.CELLULAR))
        assertNull(sourceFeature(SourceId.TINYSA))
    }
}
