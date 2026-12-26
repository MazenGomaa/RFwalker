package com.rfwalker.app.recording

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import com.rfwalker.core.source.RateSettings
import com.rfwalker.app.radio.RateStore
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.data.MetricStatEntity
import com.rfwalker.app.radio.SourceRates
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.SessionKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class FakeStore : SessionStore {
    var nextId = 1L
    val created = mutableListOf<Long>()
    val finished = mutableListOf<Pair<Long, EndReason>>()
    val cancelled = mutableListOf<Long>()
    val createdSources = mutableListOf<Set<SourceId>>()
    val markerRows = MutableStateFlow<List<MarkerEntity>>(emptyList())

    override suspend fun create(
        name: String, kind: SessionKind, plannedLengthS: Int?, lowPower: Boolean, sources: Set<SourceId>,
        sim1Operator: String?, sim2Operator: String?, settingsSnapshotJson: String,
    ): Long = nextId++.also { created += it; createdSources += sources }

    override suspend fun finish(id: Long, reason: EndReason, endWallMs: Long, endElapsedNs: Long): List<MetricStatEntity> {
        finished += id to reason
        return emptyList()
    }

    override suspend fun cancel(id: Long) { cancelled += id }
    override suspend fun addMarker(sessionId: Long, number: Int, elapsedNs: Long, wallMs: Long, note: String?) {
        markerRows.value = markerRows.value + MarkerEntity(sessionId = sessionId, number = number, elapsedNs = elapsedNs, wallMs = wallMs, note = note)
    }
    override suspend fun setMarkerNote(sessionId: Long, number: Int, note: String?) {
        markerRows.value = markerRows.value.map { if (it.number == number) it.copy(note = note) else it }
    }
    override fun markers(sessionId: Long): Flow<List<MarkerEntity>> = markerRows.map { l -> l.filter { it.sessionId == sessionId } }
    override suspend fun sessionNames(): Set<String> = emptySet()
}

private class FakeEnv : RecordingEnv {
    var remembered: Pair<Set<SourceId>, Int?>? = null
    override suspend fun rememberChoice(sources: Set<SourceId>, timedLengthS: Int?, lowPower: Boolean) { remembered = sources to timedLengthS }
    override suspend fun snapshotJson(lowPower: Boolean) = """{"lowPower":$lowPower}"""
    override suspend fun watchedSsids(): Set<String> = emptySet()
    var stars: Map<String, String?> = emptyMap()
    override suspend fun starredBle(): Map<String, String?> = stars
    override suspend fun storeGnssPosition() = false
    override fun simOperators(): Pair<String?, String?> = null to null
}

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingManagerTest {
    private val store = FakeStore()
    private val env = FakeEnv()
    private val rates = SourceRates(object : RateStore { override val rateSettings = flowOf(RateSettings()) }, CoroutineScope(Dispatchers.Unconfined))
    /** Every BLE filter the manager applied, in order (null = unfiltered). */
    private val filters = mutableListOf<Set<String>?>()

    /** Sources the capability gate allows (the app passes the gate's allowedSources()). */
    private var allowed: Set<SourceId> = setOf(SourceId.CELLULAR, SourceId.WIFI, SourceId.BLE, SourceId.GNSS)

    private fun TestScope.manager(): RecordingManager {
        val clock = object : TimeSource {
            override fun elapsedNs() = (5_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        return RecordingManager(
            store, { Recorder(emptyMap(), {}, clock, backgroundScope) {} }, env, rates, clock, backgroundScope,
            allowedSources = { allowed },
        ) { filters += it }
    }

    private fun timed(lengthS: Int = 30, lowPower: Boolean = false) =
        StartRequest(SessionKind.TIMED, "Timed 14:05", lengthS, setOf(SourceId.CELLULAR), lowPower)
    private fun log(lowPower: Boolean = false) =
        StartRequest(SessionKind.LOG, "Log 14:05", null, setOf(SourceId.CELLULAR, SourceId.WIFI), lowPower)

    private val TestScope.active get() = (lastManager!!.state.value as RecordingState.Active)
    private var lastManager: RecordingManager? = null

    private fun withBle(lowPower: Boolean) =
        StartRequest(SessionKind.LOG, "Log 14:05", null, setOf(SourceId.CELLULAR, SourceId.BLE, SourceId.GNSS), lowPower)

    @Test fun cutSourcesAreDroppedFromTheRequest() = runTest(StandardTestDispatcher()) {
        allowed = setOf(SourceId.CELLULAR, SourceId.WIFI)
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = false)); runCurrent()
        assertEquals(setOf(SourceId.CELLULAR), m.currentConfig!!.sources)
        assertEquals(setOf(SourceId.CELLULAR), active.sources)
        assertEquals(setOf(SourceId.CELLULAR), store.createdSources.single())
        // The saved choice keeps what the owner picked, so a restored source comes back next time.
        assertEquals(setOf(SourceId.CELLULAR, SourceId.BLE, SourceId.GNSS), env.remembered!!.first)
        m.stop(); runCurrent()
    }

    @Test fun lowPowerHoldsBleWhenStarred() = runTest(StandardTestDispatcher()) {
        env.stars = mapOf("AA:BB:CC:DD:EE:01" to "Tag")
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = true)); runCurrent()
        val cfg = m.currentConfig!!
        assertEquals(setOf(SourceId.CELLULAR, SourceId.BLE), cfg.sources)
        assertEquals(setOf("AA:BB:CC:DD:EE:01"), cfg.bleTargets)
        m.stop(); runCurrent()
    }

    @Test fun lowPowerSkipsBleWithoutStars() = runTest(StandardTestDispatcher()) {
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = true)); runCurrent()
        assertEquals(setOf(SourceId.CELLULAR), m.currentConfig!!.sources)
        assertTrue(m.currentConfig!!.bleTargets.isEmpty())
        m.stop(); runCurrent()
    }

    @Test fun normalRecordingStarsAreTargets() = runTest(StandardTestDispatcher()) {
        env.stars = mapOf("AA:BB:CC:DD:EE:01" to null)
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = false)); runCurrent()
        assertEquals(setOf(SourceId.CELLULAR, SourceId.BLE, SourceId.GNSS), m.currentConfig!!.sources)
        assertEquals(setOf("AA:BB:CC:DD:EE:01"), m.currentConfig!!.bleTargets)
        m.stop(); runCurrent()
    }

    @Test fun starsSnapshotAtStart() = runTest(StandardTestDispatcher()) {
        env.stars = mapOf("AA:BB:CC:DD:EE:01" to null)
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = false)); runCurrent()
        env.stars = env.stars + ("AA:BB:CC:DD:EE:02" to null) // starred while recording
        advanceTimeBy(3_000); runCurrent()
        assertEquals(setOf("AA:BB:CC:DD:EE:01"), m.currentConfig!!.bleTargets)
        m.stop(); runCurrent()
        assertEquals(null, m.currentConfig)
    }

    @Test fun screenOffFiltersToStarsAndBack() = runTest(StandardTestDispatcher()) {
        env.stars = mapOf("AA:BB:CC:DD:EE:01" to null)
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = false)); runCurrent()
        assertTrue(filters.isEmpty()) // screen on, normal: unfiltered, nothing to change
        m.setScreenOn(false); runCurrent()
        m.setScreenOn(false); runCurrent() // same state again: no second change
        m.setScreenOn(true); runCurrent()
        assertEquals(listOf(setOf("AA:BB:CC:DD:EE:01"), null), filters)
        assertEquals(null, active.bleFilteredTo)
        m.stop(); runCurrent()
    }

    @Test fun screenOffWithoutStarsKeepsUnfiltered() = runTest(StandardTestDispatcher()) {
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = false)); runCurrent()
        m.setScreenOn(false); runCurrent()
        assertTrue(filters.isEmpty())
        m.stop(); runCurrent()
    }

    @Test fun lowPowerWithStarsFiltersFromStartAndClearsAtStop() = runTest(StandardTestDispatcher()) {
        env.stars = mapOf("AA:BB:CC:DD:EE:01" to null, "AA:BB:CC:DD:EE:02" to null)
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = true)); runCurrent()
        assertEquals(listOf<Set<String>?>(setOf("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:02")), filters)
        assertEquals(2, active.bleFilteredTo)
        m.stop(); runCurrent()
        assertEquals(null, filters.last())
    }

    @Test fun noFilterChangeWhilePaused() = runTest(StandardTestDispatcher()) {
        env.stars = mapOf("AA:BB:CC:DD:EE:01" to null)
        val m = manager().also { lastManager = it }
        m.start(withBle(lowPower = false)); runCurrent()
        m.pause(); runCurrent()
        m.setScreenOn(false); runCurrent()
        assertTrue(filters.isEmpty())
        m.resume(); runCurrent()
        assertEquals(listOf<Set<String>?>(setOf("AA:BB:CC:DD:EE:01")), filters)
        m.stop(); runCurrent()
    }

    @Test fun noBleSourceNoFilter() = runTest(StandardTestDispatcher()) {
        env.stars = mapOf("AA:BB:CC:DD:EE:01" to null)
        val m = manager().also { lastManager = it }
        m.start(log(lowPower = false)); runCurrent() // cellular + Wi-Fi only
        m.setScreenOn(false); runCurrent()
        assertTrue(filters.isEmpty())
        m.stop(); runCurrent()
    }

    @Test fun timedEndsAfterLengthAndFinishes() = runTest(StandardTestDispatcher()) {
        val m = manager().also { lastManager = it }
        m.start(timed(30)); runCurrent()
        advanceTimeBy(10_000); runCurrent()
        assertEquals(20, active.remainingS)
        advanceTimeBy(20_500); runCurrent()
        val f = m.state.value as RecordingState.Finished
        assertEquals(EndReason.TIMED_DONE, f.reason)
        assertEquals(listOf(1L to EndReason.TIMED_DONE), store.finished)
        assertEquals(setOf(SourceId.CELLULAR) to 30, env.remembered)
    }

    @Test fun extendAddsFifteenCappedAt120() = runTest(StandardTestDispatcher()) {
        val m = manager().also { lastManager = it }
        m.start(timed(100)); runCurrent()
        m.extendTimed(); runCurrent()
        assertEquals(115, active.lengthS)
        m.extendTimed(); runCurrent()
        assertEquals(120, active.lengthS)
        advanceTimeBy(116_000); runCurrent()
        assertTrue(m.state.value is RecordingState.Active)
        advanceTimeBy(5_000); runCurrent()
        assertTrue(m.state.value is RecordingState.Finished)
    }

    @Test fun timedIgnoresPause() = runTest(StandardTestDispatcher()) {
        val m = manager().also { lastManager = it }
        m.start(timed()); runCurrent()
        m.pause(); runCurrent()
        assertFalse(active.paused)
    }

    @Test fun cancelDeletesAndReturnsIdle() = runTest(StandardTestDispatcher()) {
        val m = manager()
        m.start(timed()); runCurrent()
        m.cancel(); runCurrent()
        assertEquals(RecordingState.Idle, m.state.value)
        assertEquals(listOf(1L), store.cancelled)
        assertTrue(store.finished.isEmpty())
        assertFalse(rates.lowPower.value)
    }

    @Test fun secondStartRefused() = runTest(StandardTestDispatcher()) {
        val m = manager()
        m.start(log()); runCurrent()
        try {
            m.start(log()); fail("second start must be refused")
        } catch (e: IllegalStateException) {
            // expected
        }
        assertEquals(1, store.created.size)
    }

    @Test fun startAfterFinishedIsAllowed() = runTest(StandardTestDispatcher()) {
        val m = manager()
        m.start(timed(10)); runCurrent()
        advanceTimeBy(11_000); runCurrent()
        assertTrue(m.state.value is RecordingState.Finished)
        m.start(timed(10)); runCurrent()
        assertTrue(m.state.value is RecordingState.Active)
    }

    @Test fun markNumbersIncrease() = runTest(StandardTestDispatcher()) {
        val m = manager().also { lastManager = it }
        m.start(log()); runCurrent()
        assertEquals(1, m.mark()); assertEquals(2, m.mark("door"))
        runCurrent(); advanceTimeBy(1_100); runCurrent()
        assertEquals(listOf(1, 2), active.markers.map { it.number })
        assertEquals("door", active.markers[1].note)
    }

    @Test fun markWhilePausedIsStored() = runTest(StandardTestDispatcher()) {
        val m = manager().also { lastManager = it }
        m.start(log()); runCurrent()
        m.pause(); runCurrent()
        assertTrue(active.paused)
        assertEquals(1, m.mark("while paused"))
        assertEquals(1, store.markerRows.value.size)
    }

    @Test fun lowPowerSetAndClearedOnStop() = runTest(StandardTestDispatcher()) {
        val m = manager()
        m.start(log(lowPower = true)); runCurrent()
        assertTrue(rates.lowPower.value)
        m.fastWhileOpen(SourceId.CELLULAR, true)
        assertEquals(setOf(SourceId.CELLULAR), rates.fastWhileOpen.value)
        m.stop(); runCurrent()
        assertFalse(rates.lowPower.value)
        assertTrue(rates.fastWhileOpen.value.isEmpty())
    }

    @Test fun stopTwiceFinishesOnce() = runTest(StandardTestDispatcher()) {
        val m = manager()
        m.start(log()); runCurrent()
        m.stop(); m.stop(); runCurrent()
        assertEquals(1, store.finished.size)
        assertEquals(EndReason.STOPPED, (m.state.value as RecordingState.Finished).reason)
        m.dismissResult()
        assertEquals(RecordingState.Idle, m.state.value)
    }
}
