package com.rfwalker.app.radio.ble

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BleScanInfo
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceOwner
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.units.Dbm
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeBleGateway(private val nowMs: () -> Long) : BleGateway {
    var missing: List<String> = emptyList()
    var enabled = true
    var location = true
    var throwOnStart: RuntimeException? = null
    var failWith: Int? = null
    val startTimesMs = mutableListOf<Long>()
    /** The address filter of each start (null = unfiltered). */
    val startFilters = mutableListOf<Set<String>?>()
    var closes = 0
    var listener: BleScanListener? = null

    override fun missingPermissions() = missing
    override fun hasBle() = true
    override fun isEnabled() = enabled
    override fun isLocationEnabled() = location
    override fun extendedScanSupported() = true
    override fun startScan(listener: BleScanListener, addresses: Set<String>?): AutoCloseable {
        startTimesMs += nowMs()
        startFilters += addresses
        throwOnStart?.let { throw it }
        this.listener = listener
        failWith?.let { listener.onFailed(it) }
        return AutoCloseable { closes++ }
    }

    /** Largest number of starts inside any 30 s window. */
    fun maxStartsIn30s(): Int = startTimesMs.maxOfOrNull { t -> startTimesMs.count { it in t until t + 30_000 } } ?: 0
}

@OptIn(ExperimentalCoroutinesApi::class)
class RealBleSourceTest {
    private val owner = SourceOwner("ui.ble")

    private fun TestScope.fixture(): Triple<FakeBleGateway, RealBleSource, MutableList<ReadingBatch<BtReading>>> {
        val clock = object : TimeSource {
            override fun elapsedNs() = (1_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        val g = FakeBleGateway { testScheduler.currentTime }
        val s = RealBleSource(g, clock, backgroundScope)
        val got = mutableListOf<ReadingBatch<BtReading>>()
        backgroundScope.launch { s.readings.collect { got += it } }
        return Triple(g, s, got)
    }

    private fun advert(addr: String, ns: Long) = BleAdvReading(addr, Dbm(-60), ns)

    @Test fun startsAtOnceAndBatchesAdvertsEverySecond() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        s.start(owner); runCurrent()
        assertEquals(1, g.startTimesMs.size)
        assertEquals(SourceStatus.Running, s.status.value)
        g.listener!!.onAdverts(listOf(advert("AA", 1)))
        g.listener!!.onAdverts(listOf(advert("BB", 2), advert("AA", 3)))
        advanceTimeBy(1_000); runCurrent()
        val last = got.last().items
        assertEquals(3, last.filterIsInstance<BleAdvReading>().size)
        val info = last.filterIsInstance<BleScanInfo>().single()
        assertTrue(info.scanning)
        assertEquals(2, info.advertsInBatch)
        assertEquals(true, info.extendedScan)
        assertEquals(1, info.startsInWindow)
    }

    @Test fun callbacksDuringTheLingerAreNotCountedInTheNextBatch() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        s.start(owner); runCurrent()
        s.stop(owner); runCurrent()
        repeat(3) { g.listener!!.onAdverts(listOf(advert("AA", it.toLong()))) } // dropped: nobody holds the source
        s.start(owner); runCurrent()
        g.listener!!.onAdverts(listOf(advert("BB", 9)))
        advanceTimeBy(1_000); runCurrent()
        val last = got.last().items
        assertEquals(listOf("BB"), last.filterIsInstance<BleAdvReading>().map { it.address })
        assertEquals(1, last.filterIsInstance<BleScanInfo>().single().advertsInBatch)
    }

    @Test fun lingersFifteenSecondsThenStops() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        s.start(owner); runCurrent()
        s.stop(owner); runCurrent()
        assertEquals(SourceStatus.Idle, s.status.value)
        advanceTimeBy(14_000); runCurrent()
        assertTrue(s.isScanning)
        assertEquals(0, g.closes)
        advanceTimeBy(2_000); runCurrent()
        assertFalse(s.isScanning)
        assertEquals(1, g.closes)
        assertEquals(1, g.startTimesMs.size)
    }

    @Test fun leavingAndEnteringTenTimesQuicklyStartsOnce() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        repeat(10) {
            s.start(owner); runCurrent()
            advanceTimeBy(300); runCurrent()
            s.stop(owner); runCurrent()
            advanceTimeBy(300); runCurrent()
        }
        s.start(owner); runCurrent()
        assertEquals(1, g.startTimesMs.size)
        assertEquals(SourceStatus.Running, s.status.value)
    }

    @Test fun enteringJustAfterEachLingerStaysWithinBudget() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        repeat(10) {
            s.start(owner); runCurrent()
            s.stop(owner); runCurrent()
            advanceTimeBy(16_000); runCurrent() // linger over: the next entry needs a new start
        }
        assertTrue("max ${g.maxStartsIn30s()}", g.maxStartsIn30s() <= 5)
    }

    @Test fun failingScansNeverExceedFiveStartsPer30s() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        g.failWith = 2 // registration failed, every time
        s.start(owner); runCurrent()
        advanceTimeBy(120_000); runCurrent()
        assertTrue(g.startTimesMs.size >= 10) // it keeps retrying...
        assertEquals(5, g.maxStartsIn30s()) // ...but never asks for a 6th in 30 s
        assertTrue(s.status.value is SourceStatus.Throttled || s.status.value is SourceStatus.Error)
    }

    @Test fun throwingStartsCountAgainstTheBudgetToo() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        g.throwOnStart = IllegalStateException("scanner unavailable")
        s.start(owner); runCurrent()
        advanceTimeBy(60_000); runCurrent()
        assertTrue(g.maxStartsIn30s() <= 5)
        assertTrue(s.status.value is SourceStatus.Throttled || s.status.value is SourceStatus.Error)
    }

    @Test fun tooFrequentlyWaitsThirtySeconds() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        g.failWith = 6
        s.start(owner); runCurrent()
        g.failWith = null
        advanceTimeBy(29_000); runCurrent()
        assertEquals(1, g.startTimesMs.size)
        advanceTimeBy(2_000); runCurrent()
        assertEquals(2, g.startTimesMs.size)
        assertTrue(s.isScanning)
    }

    @Test fun plannedRestartAfter25Minutes() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        s.start(owner); runCurrent()
        advanceTimeBy(25 * 60_000L - 2_000); runCurrent()
        assertEquals(1, g.startTimesMs.size)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(2, g.startTimesMs.size)
        assertEquals(1, g.closes)
        assertTrue(s.isScanning)
    }

    @Test fun bluetoothOffAndBackOn() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        s.start(owner); runCurrent()
        g.enabled = false
        advanceTimeBy(1_000); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.RADIO_OFF), s.status.value)
        assertFalse(s.isScanning)
        assertEquals(false, got.last().items.filterIsInstance<BleScanInfo>().single().scanning)
        g.enabled = true
        advanceTimeBy(1_000); runCurrent()
        assertTrue(s.isScanning)
        assertEquals(SourceStatus.Running, s.status.value)
    }

    @Test fun missingPermissionAndLocationOffShowAState() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        g.missing = listOf("android.permission.BLUETOOTH_SCAN")
        s.start(owner); runCurrent()
        assertEquals(SourceStatus.MissingPermission(g.missing), s.status.value)
        assertEquals(0, g.startTimesMs.size)
        g.missing = emptyList(); g.location = false
        advanceTimeBy(1_000); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.LOCATION_OFF), s.status.value)
        assertEquals(0, g.startTimesMs.size)
    }

    @Test fun nothingIsEmittedWhileLingering() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        s.start(owner); runCurrent()
        s.stop(owner); runCurrent()
        val before = got.size
        g.listener!!.onAdverts(listOf(advert("AA", 1)))
        advanceTimeBy(5_000); runCurrent()
        assertEquals(before, got.size)
        assertTrue(s.readings.replayCache.isEmpty())
    }

    @Test fun filterChangeRestartsWithinBudget() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        s.start(owner); runCurrent()
        s.setAddressFilter(setOf("aa:bb:cc:dd:ee:01")); runCurrent()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(listOf(null, setOf("AA:BB:CC:DD:EE:01")), g.startFilters)
        assertEquals(1, g.closes)
        assertTrue(s.isScanning)
        advanceTimeBy(1_000); runCurrent() // the batch of the restart tick is built before the new scan starts
        assertEquals(1, got.last().items.filterIsInstance<BleScanInfo>().single().filteredTo)
        s.setAddressFilter(null); runCurrent()
        advanceTimeBy(2_000); runCurrent()
        assertEquals(null, g.startFilters.last())
        assertEquals(null, got.last().items.filterIsInstance<BleScanInfo>().single().filteredTo)
    }

    @Test fun sameFilterNoRestart() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        s.start(owner); runCurrent()
        s.setAddressFilter(setOf("AA:BB:CC:DD:EE:01")); runCurrent()
        advanceTimeBy(1_000); runCurrent()
        s.setAddressFilter(setOf("aa:bb:cc:dd:ee:01")); runCurrent()
        advanceTimeBy(3_000); runCurrent()
        assertEquals(2, g.startTimesMs.size)
        s.setAddressFilter(null); s.setAddressFilter(null); runCurrent()
        advanceTimeBy(3_000); runCurrent()
        assertEquals(3, g.startTimesMs.size)
    }

    @Test fun rapidFilterTogglesNeverExceedFiveStartsIn30s() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        s.start(owner); runCurrent()
        var sawThrottled = false
        repeat(10) { i ->
            s.setAddressFilter(if (i % 2 == 0) setOf("AA:BB:CC:DD:EE:01") else null); runCurrent()
            advanceTimeBy(1_000); runCurrent()
            if (s.status.value is SourceStatus.Throttled) sawThrottled = true
        }
        assertTrue("max ${g.maxStartsIn30s()}", g.maxStartsIn30s() <= 5)
        assertTrue(sawThrottled)
        // Once the window allows it, the latest filter (null, after 10 toggles) is applied.
        advanceTimeBy(40_000); runCurrent()
        assertTrue(s.isScanning)
        assertEquals(null, g.startFilters.last())
    }

    @Test fun filterSetWhileNotHeldAppliesAtNextStart() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        s.setAddressFilter(setOf("AA:BB:CC:DD:EE:01"))
        s.start(owner); runCurrent()
        assertEquals(listOf<Set<String>?>(setOf("AA:BB:CC:DD:EE:01")), g.startFilters)
    }
}
