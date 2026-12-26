package com.rfwalker.app.radio.cellular

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.DataEvent
import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Plmn
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.SourceOwner
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.units.Dbm
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

private val PLMN_A = Plmn("602", "01")
private val PLMN_B = Plmn("602", "02")

private fun lte(plmn: Plmn, ci: Long, rsrp: Int, registered: Boolean = true, measured: Long = 1) = CellObservation(
    CellIdentity(Rat.LTE, plmn.mcc, plmn.mnc, 1, ci, 10, 1300),
    CellSignal(rsrpDbm = Dbm(rsrp)), registered, measured, "raw",
)

private class FakeGateway : TelephonyGateway {
    var missing: List<String> = emptyList()
    var airplane = false
    var location = true
    var sims: List<SimInfo> = emptyList()
    var dataSub = -1
    val listeners = mutableMapOf<Int, SimListener>()
    val closed = mutableSetOf<Int>()
    var subsChanged: (() -> Unit)? = null
    var requests = mutableListOf<Int>()
    val pending = mutableMapOf<Int, (List<CellObservation>?) -> Unit>()
    var subsClosed = false

    override fun missingPermissions() = missing
    override fun isAirplaneMode() = airplane
    override fun isLocationEnabled() = location
    override fun activeSims() = sims
    override fun defaultDataSubscriptionId() = dataSub
    override fun observeSubscriptions(onChange: () -> Unit): AutoCloseable {
        subsChanged = onChange
        return AutoCloseable { subsClosed = true }
    }
    override fun listen(subscriptionId: Int, listener: SimListener): AutoCloseable {
        listeners[subscriptionId] = listener
        return AutoCloseable { closed.add(subscriptionId) }
    }
    override fun requestCellInfoUpdate(subscriptionId: Int, onResult: (List<CellObservation>?) -> Unit) {
        requests.add(subscriptionId)
        pending[subscriptionId] = onResult
    }
}

private class FakeTime : TimeSource {
    var ns = 1_000_000_000L
    override fun elapsedNs() = ns
    override fun wallMs() = 1_700_000_000_000L
}

/** Runs a new coroutine at once, as a free thread of the real dispatcher can: the ticker gets ahead of its parent. */
private object RunAtOnce : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
}

@OptIn(ExperimentalCoroutinesApi::class)
class RealCellularSourceTest {
    private val owner = SourceOwner("test")
    private val twoSims = listOf(
        SimInfo(1, 0, "Op A", PLMN_A, isEmbedded = false),
        SimInfo(2, 2, "eSIM", PLMN_B, isEmbedded = true),
        SimInfo(3, 1, "Op B", PLMN_B, isEmbedded = false),
    )

    private fun TestScope.source(
        g: FakeGateway, t: FakeTime = FakeTime(), logs: MutableList<String> = mutableListOf(),
        intervalMs: () -> Long = { 2_000L },
    ) = RealCellularSource(g, t, backgroundScope, intervalMs) { logs.add(it) }

    @Test fun intervalChangeTakesEffectNextTick() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = listOf(SimInfo(1, 0, "Op A", PLMN_A, isEmbedded = false)) }
        var intervalMs = 2_000L
        val s = source(g, intervalMs = { intervalMs })
        s.start(owner); runCurrent()
        fun answerFor(seconds: Int) = repeat(seconds) {
            g.pending.remove(1)?.invoke(listOf(lte(PLMN_A, 100, -90)))
            advanceTimeBy(1_000); runCurrent()
        }
        answerFor(20)
        val atNormal = g.requests.size
        assertTrue("normal-rate requests $atNormal", atNormal in 10..12)
        intervalMs = 5_000L
        answerFor(2) // the tick already waiting may still use 2 s
        val before = g.requests.size
        answerFor(20)
        val lowPower = g.requests.size - before
        assertTrue("low-power requests $lowPower", lowPower in 3..5)
        s.stop(owner); runCurrent()
    }

    @Test fun embeddedSubscriptionsAreIgnoredAndTheOthersListened() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = twoSims; dataSub = 3 }
        val s = source(g)
        s.start(owner); runCurrent()
        assertEquals(setOf(1, 3), g.listeners.keys)
        assertEquals(SourceStatus.Running, s.status.value)
        val batch = s.readings.replayCache.last()
        assertEquals(listOf(1, 3), batch.items.map { it.subscriptionId })
        assertEquals(listOf(false, true), batch.items.map { it.isDataSim })
        s.stop(owner); runCurrent()
    }

    @Test fun cellsAreAssignedToTheRightSimAndSignalStrengthIsKept() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = twoSims }
        val s = source(g)
        s.start(owner); runCurrent()
        val a = lte(PLMN_A, 100, -90)
        val b = lte(PLMN_B, 200, -105)
        g.listeners.getValue(1).onCellInfo(listOf(a, b)) // SIM 1's manager returns both modems' cells
        g.listeners.getValue(3).onCellInfo(listOf(b))
        g.listeners.getValue(1).onDisplayOverride(DisplayOverride.NR_NSA, 13)
        val lteLeg = CellSignalLeg(Rat.LTE, CellSignal(rsrpDbm = Dbm(-95), level = 3))
        val nrLeg = CellSignalLeg(Rat.NR, CellSignal(rsrpDbm = Dbm(-85), timingAdvanceMicros = 12))
        g.listeners.getValue(1).onSignalStrength(listOf(lteLeg, nrLeg), 4_242L, "SignalStrength:{...}")
        runCurrent()
        val items = s.readings.replayCache.last().items.associateBy { it.subscriptionId }
        assertEquals(listOf(100L), items.getValue(1).cells.map { it.identity.cellId })
        assertEquals(listOf(200L), items.getValue(3).cells.map { it.identity.cellId })
        assertEquals(Dbm(-85), items.getValue(1).nrSignalStrength?.rsrpDbm)
        assertEquals(listOf(lteLeg, nrLeg), items.getValue(1).signalLegs)
        assertEquals(4_242L, items.getValue(1).signalTimestampMillis)
        assertEquals(13, items.getValue(1).displayNetworkType)
        assertNull(items.getValue(3).displayNetworkType)
        assertEquals(DisplayOverride.NR_NSA, items.getValue(1).displayOverride)
        assertNull(items.getValue(3).nrSignalStrength)
        s.stop(owner); runCurrent()
    }

    @Test fun refreshesEveryIntervalAndNeverWhileOneIsPending() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = twoSims }
        val s = source(g)
        s.start(owner); runCurrent()
        assertEquals(listOf(1, 3), g.requests) // immediate first request, one per SIM
        advanceTimeBy(2_001); runCurrent()
        assertEquals(listOf(1, 3), g.requests) // ticks passed but the first requests are still pending
        g.pending.getValue(1).invoke(listOf(lte(PLMN_A, 100, -90))); runCurrent()
        advanceTimeBy(2_000); runCurrent()
        assertEquals(listOf(1, 3, 1), g.requests) // SIM 1 answered, so it is asked again; SIM 3 still pending
        s.stop(owner); runCurrent()
    }

    @Test fun missingPermissionReportsStatusAndListensToNothing() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = twoSims; missing = listOf("android.permission.READ_PHONE_STATE") }
        val s = source(g)
        s.start(owner); runCurrent()
        assertTrue(s.status.value is SourceStatus.MissingPermission)
        assertTrue(g.listeners.isEmpty())
        assertTrue(g.requests.isEmpty())
        s.stop(owner); runCurrent()
    }

    @Test fun noSimAirplaneAndLocationOffAreReported() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway()
        val s = source(g)
        s.start(owner); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.NO_SIM), s.status.value)
        g.sims = twoSims; g.airplane = true
        g.subsChanged!!.invoke(); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.AIRPLANE_MODE), s.status.value)
        g.airplane = false; g.location = false
        advanceTimeBy(2_001); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.LOCATION_OFF), s.status.value)
        g.location = true
        advanceTimeBy(2_000); runCurrent()
        assertEquals(SourceStatus.Running, s.status.value)
        s.stop(owner); runCurrent()
    }

    @Test fun startNeverReportsNoSimWhenSimsExist() {
        val g = FakeGateway().apply { sims = twoSims }
        val scope = CoroutineScope(RunAtOnce)
        val s = RealCellularSource(g, FakeTime(), scope, { 60_000L })
        val seen = mutableListOf<SourceStatus>()
        scope.launch { s.status.collect { seen.add(it) } }
        s.start(owner)
        assertEquals(listOf(SourceStatus.Idle, SourceStatus.Running), seen)
        s.stop(owner)
        scope.cancel()
    }

    @Test fun removingASimClosesItsListenerAndDropsItFromTheNextBatch() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = twoSims }
        val logs = mutableListOf<String>()
        val s = source(g, logs = logs)
        s.start(owner); runCurrent()
        g.listeners.getValue(1).onCellInfo(emptyList())
        g.listeners.getValue(3).onCellInfo(emptyList())
        g.listeners.getValue(1).onService(ServiceInfo(true, false, "Op A"))
        g.listeners.getValue(3).onService(ServiceInfo(true, false, "Op B"))
        runCurrent()
        g.sims = twoSims.filter { it.subscriptionId != 3 }
        g.subsChanged!!.invoke(); runCurrent()
        assertTrue(3 in g.closed)
        assertEquals(listOf(1), s.readings.replayCache.last().items.map { it.subscriptionId })
        assertTrue(logs.any { it.contains("SIM 3 removed") })
        s.stop(owner); runCurrent()
    }

    @Test fun serviceLossIsLoggedOnlyAfterTheFirstServiceStateArrived() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = listOf(twoSims[0]) }
        val logs = mutableListOf<String>()
        val s = source(g, logs = logs)
        s.start(owner); runCurrent()
        g.listeners.getValue(1).onService(ServiceInfo(true, false, "Op A")); runCurrent()
        assertFalse(logs.any { it.contains("Event") }) // service known, but no cell info yet: not in the event stream
        g.listeners.getValue(1).onCellInfo(emptyList()); runCurrent()
        assertFalse(logs.any { it.contains("service") })
        g.listeners.getValue(1).onService(ServiceInfo(false, false, null)); runCurrent()
        assertTrue(logs.any { it.contains("SIM 1 service lost") })
        s.stop(owner); runCurrent()
    }

    @Test fun stoppingClosesEverythingAndClearsTheReplay() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = twoSims }
        val s = source(g)
        s.start(owner); runCurrent()
        s.stop(owner); runCurrent()
        assertEquals(setOf(1, 3), g.closed)
        assertTrue(g.subsClosed)
        assertTrue(s.readings.replayCache.isEmpty())
        assertEquals(SourceStatus.Idle, s.status.value)
        val before = g.requests.size
        advanceTimeBy(10_000); runCurrent()
        assertEquals(before, g.requests.size) // nothing runs after stop
    }

    @Test fun dataEventsFoldIntoTheReadingAndChangesAreLogged() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = twoSims }
        val logs = mutableListOf<String>()
        val s = source(g, logs = logs)
        s.start(owner); runCurrent()
        val l = g.listeners.getValue(3)
        l.onData(DataEvent.Connection(2, 13))
        l.onData(DataEvent.Call(0))
        l.onData(DataEvent.ActiveDataSub(3))
        l.onData(DataEvent.Snapshot(13, 20, true))
        runCurrent()
        val d = s.readings.replayCache.last().items.first { it.subscriptionId == 3 }.data!!
        assertEquals(DataInfo(dataState = 2, dataNetworkType = 13, callState = 0, activeDataSubId = 3,
            voiceNetworkTypeNow = 13, dataNetworkTypeNow = 20, dataEnabled = true), d)
        assertNull(s.readings.replayCache.last().items.first { it.subscriptionId == 1 }.data)
        assertFalse(logs.any { it.contains("call") }) // first values are not changes
        l.onData(DataEvent.Call(2)); runCurrent()
        l.onData(DataEvent.Call(0)); runCurrent()
        assertTrue(logs.contains("Event: SIM 3 call started (in a call)"))
        assertTrue(logs.contains("Event: SIM 3 call ended"))
        s.stop(owner); runCurrent()
    }

    @Test fun failedRequestIsRetriedOnlyAtTheNextTick() = runTest(StandardTestDispatcher()) {
        val g = FakeGateway().apply { sims = listOf(twoSims[0]) }
        val s = source(g)
        s.start(owner); runCurrent()
        g.pending.getValue(1).invoke(null); runCurrent()
        assertEquals(1, g.requests.size)
        advanceTimeBy(2_001); runCurrent()
        assertEquals(2, g.requests.size)
        s.stop(owner); runCurrent()
    }
}
