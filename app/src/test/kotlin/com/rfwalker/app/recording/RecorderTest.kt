package com.rfwalker.app.recording

import com.rfwalker.app.data.SecondRows
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.source.Reading
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.BaseRadioSource
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.survey.EventType
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSource<T : Reading>(id: SourceId, private val initial: SourceStatus = SourceStatus.Running) :
    BaseRadioSource<T>(id) {
    var starts = 0
    override fun onStarted() { starts++; setStatus(initial) }
    override fun onStopped() {}
    fun push(b: ReadingBatch<T>) = emit(b)
    fun status(s: SourceStatus) = setStatus(s)
}

@OptIn(ExperimentalCoroutinesApi::class)
class RecorderTest {
    private val sid = 9L
    private val writes = mutableListOf<SecondRows>()
    private var failNext = 0
    private val sink = RecorderSink { rows ->
        if (failNext > 0) { failNext--; error("disk full") }
        writes += rows
    }

    private fun TestScope.clock() = object : TimeSource {
        override fun elapsedNs() = (10_000L + testScheduler.currentTime) * 1_000_000L
        override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
    }

    private val wifi = FakeSource<WifiReading>(SourceId.WIFI)
    private val cell = FakeSource<SimCellReading>(SourceId.CELLULAR)

    private fun TestScope.recorder(sources: Map<SourceId, RadioSource<*>> = mapOf(SourceId.WIFI to wifi)) =
        Recorder(sources, sink, clock(), backgroundScope) {}

    private fun config(vararg ids: SourceId) = RecorderConfig(sid, ids.toSet(), emptySet(), emptySet(), false)

    private fun TestScope.link(rssi: Int = -55) = ReadingBatch<WifiReading>(
        clock().elapsedNs(), clock().wallMs(), listOf(WifiLinkReading("Home", "aa:bb", Dbm(rssi), Mhz(2412.0))),
    )

    private val allReadings get() = writes.flatMap { it.readings }
    private val allEvents get() = writes.flatMap { it.events }

    @Test fun flushesOncePerSecond() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        r.start(config(SourceId.WIFI)); runCurrent()
        repeat(5) { wifi.push(link()); advanceTimeBy(150); runCurrent() }
        advanceTimeBy(300); runCurrent() // 1 050 ms after start
        assertEquals(1, writes.size)
        assertEquals(5, writes[0].readings.size)
        assertTrue(writes[0].readings.all { it.sessionId == sid && it.targetKey == "WIFI:CONNECTED" })
    }

    @Test fun pauseReleasesSourcesAndDropsRows() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        r.start(config(SourceId.WIFI)); runCurrent()
        assertEquals(setOf("service.recorder"), wifi.owners.map { it.name }.toSet())
        wifi.push(link()); runCurrent()
        r.pause(); runCurrent()
        assertTrue(wifi.owners.isEmpty())
        wifi.push(link(-99)); runCurrent()
        advanceTimeBy(3_000); runCurrent()
        assertEquals(listOf(-55.0), allReadings.map { it.value })
        assertTrue(r.live.value.paused)
    }

    @Test fun resumeHoldsAgainAndWritesEvent() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        r.start(config(SourceId.WIFI)); runCurrent()
        r.pause(); runCurrent()
        advanceTimeBy(2_000); runCurrent()
        r.resume(); runCurrent()
        assertEquals(2, wifi.starts)
        wifi.push(link(-60)); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        val types = allEvents.map { it.type }
        assertTrue(types.toString(), EventType.PAUSE in types && EventType.RESUME in types)
        assertEquals(listOf(-60.0), allReadings.map { it.value })
    }

    @Test fun replayedBatchFromBeforeResumeIsDropped() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        wifi.start(com.rfwalker.core.source.SourceOwner("screen")) // a screen keeps the source running
        r.start(config(SourceId.WIFI)); runCurrent()
        r.pause(); runCurrent()
        wifi.push(link(-77)); runCurrent() // received while paused; replayed to the new subscriber on resume
        advanceTimeBy(1_000)
        r.resume(); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        assertTrue(allReadings.none { it.value == -77.0 })
    }

    @Test fun eventWhilePausedIsWritten() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        r.start(config(SourceId.WIFI)); runCurrent()
        r.pause(); runCurrent()
        r.event(EventType.RATE_CHANGE, """{"source":"WIFI","fast":true}"""); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        assertTrue(allEvents.any { it.type == EventType.RATE_CHANGE && it.sessionId == sid })
    }

    @Test fun stopFlushesAndReleases() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        r.start(config(SourceId.WIFI)); runCurrent()
        wifi.push(link()); runCurrent()
        r.stop()
        assertEquals(1, allReadings.size)
        assertTrue(wifi.owners.isEmpty())
        val before = writes.size
        advanceTimeBy(5_000); runCurrent()
        assertEquals(before, writes.size) // no ticker left
    }

    @Test fun failedWriteRetriedNextSecond() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        failNext = 1
        r.start(config(SourceId.WIFI)); runCurrent()
        wifi.push(link(-50)); runCurrent()
        advanceTimeBy(1_050); runCurrent() // first flush fails
        assertTrue(writes.isEmpty())
        wifi.push(link(-51)); runCurrent()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(listOf(-50.0, -51.0), allReadings.map { it.value })
    }

    @Test fun disabledSourceWritesStatusEventOnly() = runTest(StandardTestDispatcher()) {
        val noSim = FakeSource<SimCellReading>(SourceId.CELLULAR, SourceStatus.Disabled(DisabledReason.NO_SIM))
        val r = recorder(mapOf(SourceId.CELLULAR to noSim, SourceId.WIFI to wifi))
        r.start(config(SourceId.CELLULAR, SourceId.WIFI)); runCurrent()
        wifi.push(link()); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        val status = allEvents.filter { it.type == EventType.SOURCE_STATUS && it.detailJson.contains("CELLULAR") }
        assertEquals(1, status.size)
        assertTrue(status[0].detailJson, status[0].detailJson.contains("NO_SIM"))
        assertTrue(allReadings.none { it.source == "CELLULAR" })
        assertEquals(1, allReadings.size)
    }

    @Test fun demoSwitchWritesEventAndKeepsRecording() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        r.start(config(SourceId.WIFI)); runCurrent()
        wifi.status(SourceStatus.Idle); runCurrent()
        wifi.status(SourceStatus.Running); runCurrent()
        wifi.push(link()); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        val statuses = allEvents.filter { it.type == EventType.SOURCE_STATUS }.map { it.detailJson }
        assertTrue(statuses.toString(), statuses.any { it.contains("Idle") })
        assertTrue(statuses.toString(), statuses.count { it.contains("Running") } >= 2)
        assertEquals(1, allReadings.size)
    }

    @Test fun cellularEventsAndNoServiceShownLive() = runTest(StandardTestDispatcher()) {
        val r = recorder(mapOf(SourceId.CELLULAR to cell))
        r.start(config(SourceId.CELLULAR)); runCurrent()
        fun sim(inService: Boolean) = SimCellReading(3, 0, "we", null, false, ServiceInfo(inService, false, "we"),
            DisplayOverride.NONE, emptyList(), emptyList(), null)
        cell.push(ReadingBatch(clock().elapsedNs(), clock().wallMs(), listOf(sim(true)))); runCurrent()
        cell.push(ReadingBatch(clock().elapsedNs(), clock().wallMs(), listOf(sim(false)))); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        assertTrue(allEvents.any { it.type == EventType.SERVICE_LOST })
        // In service without cells yet = unknown, no sample; out of service = a "no service" sample.
        assertEquals(listOf<String?>(null), writes.flatMap { it.cellSamples }.map { it.rat })
        assertEquals("No service", r.live.value.targets.single { it.targetKey == "CELL:SIM1" }.valueText)
    }

    /** Two SIMs in service whose cells were measured at [measuredNs] (S24: a new measurement about every 2 s). */
    private fun TestScope.twoSims(measuredNs: Long) = ReadingBatch(clock().elapsedNs(), clock().wallMs(), listOf(0, 1).map { slot ->
        SimCellReading(
            3 - slot, slot, "op$slot", null, slot == 1, ServiceInfo(true, false, "op$slot"), DisplayOverride.NONE,
            listOf(CellObservation(CellIdentity(Rat.LTE, "602", "0$slot", 1, 77L, 30 + slot, 1300), CellSignal(rsrpDbm = Dbm(-90 - slot)), true, measuredNs, "raw")),
            emptyList(), null,
        )
    })

    @Test fun cellularWritesOneRowPerSimPerSecondAndSnapshotsOnlyWhenNew() = runTest(StandardTestDispatcher()) {
        val r = recorder(mapOf(SourceId.CELLULAR to cell))
        r.start(config(SourceId.CELLULAR)); runCurrent()
        // 30 s; the source re-emits both SIMs every 200 ms (other callbacks), the cells are re-measured every 2 s.
        var measured = clock().elapsedNs()
        repeat(150) { i ->
            if (i % 10 == 0) measured = clock().elapsedNs()
            cell.push(twoSims(measured)); runCurrent()
            advanceTimeBy(200); runCurrent()
        }
        val samples = writes.flatMap { it.cellSamples }
        for (slot in 0..1) {
            val mine = samples.filter { it.simSlot == slot }
            assertTrue("slot $slot: ${mine.size} samples", mine.size in 29..30)
            assertEquals(15, mine.mapNotNull { it.measuredElapsedNs }.distinct().size)
            assertEquals(15, writes.flatMap { it.cellSnapshots }.count { it.simSlot == slot })
        }
        val rsrp = allReadings.filter { it.metric == "LTE.RSRP" && it.simSlot == 0 }
        assertEquals(samples.count { it.simSlot == 0 }, rsrp.size)
    }

    @Test fun staleSimStopsAfterTenSeconds() = runTest(StandardTestDispatcher()) {
        val r = recorder(mapOf(SourceId.CELLULAR to cell))
        r.start(config(SourceId.CELLULAR)); runCurrent()
        val measured = clock().elapsedNs()
        repeat(40) { cell.push(twoSims(measured)); runCurrent(); advanceTimeBy(500); runCurrent() } // 20 s, never re-measured
        val slot0 = writes.flatMap { it.cellSamples }.filter { it.simSlot == 0 }
        assertEquals(10, slot0.size) // ticks at 1 … 10 s; from 11 s the value is too old
        assertEquals(1, writes.flatMap { it.cellSnapshots }.count { it.simSlot == 0 })
    }

    @Test fun resumeDoesNotLookLikeSimRemovedAndAdded()= runTest(StandardTestDispatcher()) {
        val r = recorder(mapOf(SourceId.CELLULAR to cell))
        r.start(config(SourceId.CELLULAR)); runCurrent()
        fun sim(service: ServiceInfo?) = SimCellReading(3, 0, "we", null, false, service, DisplayOverride.NONE, emptyList(), emptyList(), null)
        fun push(s: ServiceInfo?) { cell.push(ReadingBatch(clock().elapsedNs(), clock().wallMs(), listOf(sim(s)))); }
        push(ServiceInfo(true, false, "we")); runCurrent()
        r.pause(); runCurrent()
        advanceTimeBy(2_000)
        r.resume(); runCurrent()
        // The source restarted: its first batch has no service state yet, then the state arrives.
        advanceTimeBy(10); push(null); runCurrent()
        advanceTimeBy(10); push(ServiceInfo(true, false, "we")); runCurrent()
        advanceTimeBy(1_100); runCurrent()
        val types = allEvents.map { it.type }
        assertTrue(types.toString(), EventType.SIM_ADDED !in types && EventType.SIM_REMOVED !in types)
    }

    @Test fun activeTimeExcludesPause() = runTest(StandardTestDispatcher()) {
        val r = recorder()
        r.start(config(SourceId.WIFI)); runCurrent()
        advanceTimeBy(3_000); runCurrent()
        r.pause(); runCurrent()
        advanceTimeBy(5_000); runCurrent()
        r.resume(); runCurrent()
        advanceTimeBy(2_000); runCurrent()
        assertEquals(5_000_000_000L, r.activeNs())
    }
}
