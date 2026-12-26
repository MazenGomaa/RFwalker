package com.rfwalker.app.capability

import com.rfwalker.core.capability.CapabilityReport
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.FeatureState
import com.rfwalker.core.capability.Override
import com.rfwalker.core.capability.ProbeKeys as K
import com.rfwalker.core.capability.ProbeValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory store; a new [FeatureGateHolder] on the same store stands for an app restart. */
class FakeCapabilityStore(
    var reportJson: String? = null,
    var overridesMap: Map<Feature, Override> = emptyMap(),
    var done: Boolean = false,
) : CapabilityStore {
    private val o = MutableStateFlow(overridesMap)
    private val r = MutableStateFlow(reportJson?.let { CapabilityReport.parse(it) })
    override suspend fun load() = StoredCapabilities(
        report = reportJson?.let { CapabilityReport.parse(it) },
        reportInvalid = reportJson != null && CapabilityReport.parse(reportJson!!) == null,
        overrides = overridesMap, firstRunDone = done,
    )
    override suspend fun saveReport(r: CapabilityReport) { reportJson = r.toJson(); this.r.value = r }
    override suspend fun setOverride(f: Feature, o: Override) {
        overridesMap = if (o == Override.AUTO) overridesMap - f else overridesMap + (f to o); this.o.value = overridesMap
    }
    override suspend fun setFirstRunDone() { done = true }
    override val overrides: Flow<Map<Feature, Override>> = o
    override val report: Flow<CapabilityReport?> = r
}

class FeatureGateHolderTest {
    private val rttCut = CapabilityReport(
        CapabilityReport.SCHEMA, 1L, "0.0.1 (1)", 34, "test",
        mapOf(K.PM_WIFI to ProbeValue.Bool(true), K.PM_WIFI_RTT to ProbeValue.Bool(false)),
    )

    @Test fun noReportGivesAllOn() {
        val h = FeatureGateHolder(FakeCapabilityStore())
        assertTrue(h.gate.value.cut().isEmpty())
        assertFalse(h.startup.reportInvalid)
        assertFalse(h.firstRunDone.value)
    }

    @Test fun invalidReportGivesAllOnAndFlag() {
        val h = FeatureGateHolder(FakeCapabilityStore(reportJson = "{broken", done = true))
        assertTrue(h.gate.value.cut().isEmpty())
        assertTrue(h.startup.reportInvalid)
    }

    @Test fun storedReportAndOverridesApplyAtStart() {
        val h = FeatureGateHolder(FakeCapabilityStore(rttCut.toJson(), mapOf(Feature.WIFI_DIRECT to Override.OFF), true))
        assertEquals(FeatureState.CUT, h.gate.value.state(Feature.WIFI_RTT))
        assertEquals(FeatureState.FORCED_OFF, h.gate.value.state(Feature.WIFI_DIRECT))
    }

    @Test fun overridesSavedAfterStartDoNotChangeGate() = runBlocking {
        val store = FakeCapabilityStore(rttCut.toJson(), done = true)
        val h = FeatureGateHolder(store)
        val before = h.gate.value
        store.setOverride(Feature.WIFI_RTT, Override.ON)
        assertTrue(h.gate.value === before)
        assertFalse(h.gate.value.isOn(Feature.WIFI_RTT))
        // After a restart it applies.
        assertTrue(FeatureGateHolder(store).gate.value.isOn(Feature.WIFI_RTT))
    }

    @Test fun finishFirstRunAppliesReport() = runBlocking {
        val h = FeatureGateHolder(FakeCapabilityStore())
        h.finishFirstRun(rttCut)
        assertFalse(h.gate.value.isOn(Feature.WIFI_RTT))
        assertTrue(h.firstRunDone.value)
    }

    @Test fun firstRunNotDoneUntilContinue() = runBlocking {
        val store = FakeCapabilityStore()
        store.saveReport(rttCut)
        assertFalse(FeatureGateHolder(store).firstRunDone.value)
    }
}
