package com.rfwalker.app.capability

import com.rfwalker.app.ui.capability.CapabilityViewModel
import com.rfwalker.core.capability.Area
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.ProbeAnswers
import com.rfwalker.core.capability.ProbeKeys as K
import com.rfwalker.core.capability.ProbeValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FakeProbe(private val answers: ProbeAnswers) : CapabilityProbe {
    var runs = 0
    override suspend fun run(onArea: (Area) -> Unit): ProbeAnswers {
        runs++
        Area.entries.forEach(onArea)
        return answers
    }
}

object FakeEnv : CapabilityEnv {
    override fun wallMs() = 42L
    override val appVersion = "0.0.1 (1)"
    override val sdkInt = 34
    override val model = "Google sdk_gphone64"
}

@OptIn(ExperimentalCoroutinesApi::class)
class CapabilityViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val rttCut = mapOf(K.PM_WIFI to ProbeValue.Bool(true), K.PM_WIFI_RTT to ProbeValue.Bool(false))

    @Test fun runCheckFillsProgressAndReport() {
        val vm = CapabilityViewModel(FeatureGateHolder(FakeCapabilityStore()), FakeProbe(rttCut), FakeCapabilityStore(), FakeEnv)
        vm.runCheck()
        val p = vm.progress.value
        assertEquals(Area.entries.toSet(), p.done)
        assertEquals(rttCut, p.report?.answers)
        assertEquals("0.0.1 (1)", p.report?.appVersion)
        assertEquals(42L, p.report?.wallMs)
        assertEquals(listOf(Feature.WIFI_RTT), p.cut)
    }

    @Test fun finishFirstRunAppliesGate() {
        val store = FakeCapabilityStore()
        val holder = FeatureGateHolder(store)
        val vm = CapabilityViewModel(holder, FakeProbe(rttCut), store, FakeEnv)
        vm.runCheck()
        vm.finishFirstRun()
        assertTrue(holder.firstRunDone.value)
        assertFalse(holder.gate.value.isOn(Feature.WIFI_RTT))
        assertTrue(store.done)
    }

    @Test fun settingsRecheckWithBluetoothOffKeepsStoredAnswers() = kotlinx.coroutines.runBlocking {
        val store = FakeCapabilityStore(done = true)
        val earlier = com.rfwalker.core.capability.CapabilityReport(
            com.rfwalker.core.capability.CapabilityReport.SCHEMA, 7L, FakeEnv.appVersion, FakeEnv.sdkInt, FakeEnv.model,
            mapOf(K.BT_CODED_PHY to ProbeValue.Bool(false)),
        )
        store.saveReport(earlier)
        val btOff = mapOf(K.BT_CODED_PHY to ProbeValue.NotCheckable(com.rfwalker.core.capability.CapabilityReport.BLUETOOTH_OFF))
        val vm = CapabilityViewModel(FeatureGateHolder(store), FakeProbe(btOff), store, FakeEnv)
        vm.runCheck(save = true)
        val saved = com.rfwalker.core.capability.CapabilityReport.parse(store.reportJson!!)!!
        assertEquals(ProbeValue.Bool(false), saved.answers[K.BT_CODED_PHY])
        assertEquals(mapOf(K.BT_CODED_PHY to 7L), saved.carriedFromMs)
        assertEquals(42L, saved.wallMs)
        // The first run (no save) never merges.
        val first = CapabilityViewModel(FeatureGateHolder(store), FakeProbe(btOff), store, FakeEnv)
        first.runCheck()
        assertTrue(first.progress.value.report!!.carriedFromMs.isEmpty())
    }

    @Test fun finishBeforeReportDoesNothing() {
        val store = FakeCapabilityStore()
        val holder = FeatureGateHolder(store)
        val vm = CapabilityViewModel(holder, FakeProbe(rttCut), store, FakeEnv)
        vm.finishFirstRun()
        assertFalse(holder.firstRunDone.value)
        assertNull(store.reportJson)
    }
}
