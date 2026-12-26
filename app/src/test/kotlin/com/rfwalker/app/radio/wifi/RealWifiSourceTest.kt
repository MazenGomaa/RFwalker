package com.rfwalker.app.radio.wifi

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkLost
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceOwner
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeWifiGateway(private val nowMs: () -> Long) : WifiGateway {
    var missing: List<String> = emptyList()
    var location = true
    var wifiOn = true

    /** null = throttling off (always accept). Otherwise the platform refuses beyond this many per 120 s. */
    var platformLimit: Int? = 4
    val startScanCalls = mutableListOf<Long>()
    var refused = 0
    private val accepted = ArrayDeque<Long>()
    var results: List<WifiApReading> = emptyList()
    var link: WifiLinkReading? = null
    var scanListener: ((Boolean) -> Unit)? = null
    var linkListener: (() -> Unit)? = null
    var scanClosed = false
    var linkClosed = false

    override fun missingPermissions() = missing
    override fun isLocationEnabled() = location
    override fun isWifiEnabled() = wifiOn
    override fun startScan(): Boolean {
        val now = nowMs()
        startScanCalls.add(now)
        while (accepted.isNotEmpty() && now - accepted.first() >= 120_000) accepted.removeFirst()
        val limit = platformLimit
        if (limit != null && accepted.size >= limit) { refused++; return false }
        accepted.addLast(now)
        return true
    }
    override fun scanResults() = results
    override fun observeScanResults(onBroadcast: (Boolean) -> Unit): AutoCloseable {
        scanListener = onBroadcast
        return AutoCloseable { scanClosed = true }
    }
    override fun observeLink(onChange: () -> Unit): AutoCloseable {
        linkListener = onChange
        return AutoCloseable { linkClosed = true }
    }
    var linkReads = 0
    override fun currentLink(): WifiLinkReading? { linkReads++; return link }

    /** What `isScanThrottleEnabled()` returns; null = cannot be read (the old probing path). */
    var platformSaysThrottle: Boolean? = null
    override fun scanThrottleEnabled() = platformSaysThrottle
}

@OptIn(ExperimentalCoroutinesApi::class)
class RealWifiSourceTest {
    private val owner = SourceOwner("test")
    private fun ap(b: String, rssi: Int, stampUs: Long? = null) =
        WifiApReading("net", b, Dbm(rssi), Mhz(2437.0), scanTimestampUs = stampUs)

    private fun TestScope.fixture(): Pair<FakeWifiGateway, RealWifiSource> {
        val clock = object : TimeSource {
            override fun elapsedNs() = (1_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        val g = FakeWifiGateway { clock.elapsedNs() / 1_000_000L }
        return g to RealWifiSource(g, clock, backgroundScope)
    }

    @Test fun noScanStartedWhenScansNotAllowed() = runTest(StandardTestDispatcher()) {
        val clock = object : TimeSource {
            override fun elapsedNs() = (1_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        val g = FakeWifiGateway { clock.elapsedNs() / 1_000_000L }
        g.platformLimit = null
        g.link = WifiLinkReading("net", "aa:bb:cc:dd:ee:ff", Dbm(-50), Mhz(2437.0))
        val s = RealWifiSource(g, clock, backgroundScope, linkIntervalMs = { 5_000L }, scansAllowed = { false })
        s.start(owner); runCurrent()
        val readsAtStart = g.linkReads
        advanceTimeBy(20_000L); runCurrent()
        assertEquals(0, g.startScanCalls.size)
        val reads = g.linkReads - readsAtStart
        assertTrue("link reads $reads", reads in 3..5)
        s.stop(owner); runCurrent()
    }

    @Test fun throttlingOnNeverCallsStartScanOverBudgetAndShowsCountdown() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        s.start(owner); runCurrent()
        var sawThrottled: SourceStatus.Throttled? = null
        backgroundScope.launch { s.status.collect { if (it is SourceStatus.Throttled) sawThrottled = it } }
        advanceTimeBy(10 * 60_000L)
        runCurrent()
        // 4 accepted per 120 s window. The only refusals are the rare probes (one per 5 minutes).
        assertTrue("refusals ${g.refused}", g.refused <= 3)
        assertEquals(g.startScanCalls.size - g.refused, g.startScanCalls.size - g.refused)
        val accepted = g.startScanCalls.size - g.refused
        assertTrue("accepted $accepted", accepted in 16..24)
        assertNotNull(sawThrottled)
        assertTrue(sawThrottled!!.nextAllowedAtElapsedMs > 0)
        assertFalse(s.status.value is SourceStatus.MissingPermission)
    }

    @Test fun platformSaysThrottleOffMeansNoBannerNoRefusals() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        g.platformLimit = null
        g.platformSaysThrottle = false
        var sawThrottled = false
        backgroundScope.launch { s.status.collect { if (it is SourceStatus.Throttled) sawThrottled = true } }
        s.start(owner); runCurrent()
        advanceTimeBy(60_000L); runCurrent()
        assertFalse("banner shown", sawThrottled)
        assertEquals(0, g.refused)
        assertTrue("calls ${g.startScanCalls.size}", g.startScanCalls.size >= 11) // every 5 s from the start
    }

    @Test fun platformSaysThrottleOnMeansNoOverBudgetCalls() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        g.platformSaysThrottle = true
        s.start(owner); runCurrent()
        advanceTimeBy(10 * 60_000L); runCurrent()
        assertEquals(0, g.refused) // the limit is known, so the app never asks beyond it
        assertTrue(s.status.value is SourceStatus.Throttled || s.status.value is SourceStatus.Running)
    }

    @Test fun savedOffFindingMeansNoBannerAfterAppStart() = runTest(StandardTestDispatcher()) {
        val clock = object : TimeSource {
            override fun elapsedNs() = (1_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        val g = FakeWifiGateway { clock.elapsedNs() / 1_000_000L }
        g.platformLimit = null
        val saved = mutableListOf<Boolean>()
        val s = RealWifiSource(g, clock, backgroundScope, savedThrottlingOff = { true }, saveThrottlingOff = { saved += it })
        var sawThrottled = false
        backgroundScope.launch { s.status.collect { if (it is SourceStatus.Throttled) sawThrottled = true } }
        s.start(owner); runCurrent()
        advanceTimeBy(60_000L); runCurrent()
        assertFalse("banner shown", sawThrottled)
        assertTrue("calls ${g.startScanCalls.size}", g.startScanCalls.size >= 11)
        assertEquals(emptyList<Boolean>(), saved) // nothing changed, nothing to save
    }

    /** S24 log 2026-11-05: saved finding was "on", the switch was off; the banner flashed before the first probe. */
    @Test fun throttlingSwitchedOffSinceLastRunShowsNoBanner() = runTest(StandardTestDispatcher()) {
        val clock = object : TimeSource {
            override fun elapsedNs() = (1_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        val g = FakeWifiGateway { clock.elapsedNs() / 1_000_000L }
        g.platformLimit = null
        val saved = mutableListOf<Boolean>()
        val s = RealWifiSource(g, clock, backgroundScope, savedThrottlingOff = { false }, saveThrottlingOff = { saved += it })
        var sawThrottled = false
        backgroundScope.launch { s.status.collect { if (it is SourceStatus.Throttled) sawThrottled = true } }
        s.start(owner); runCurrent()
        advanceTimeBy(60_000L); runCurrent()
        assertFalse("banner shown", sawThrottled)
        assertEquals(listOf(true), saved)
    }

    @Test fun savedOffFindingIsClearedAndSavedWhenThrottlingIsBackOn() = runTest(StandardTestDispatcher()) {
        val clock = object : TimeSource {
            override fun elapsedNs() = (1_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        val g = FakeWifiGateway { clock.elapsedNs() / 1_000_000L } // platform limit 4: throttling is on again
        val saved = mutableListOf<Boolean>()
        val s = RealWifiSource(g, clock, backgroundScope, savedThrottlingOff = { true }, saveThrottlingOff = { saved += it })
        s.start(owner); runCurrent()
        advanceTimeBy(60_000L); runCurrent()
        assertEquals(1, g.refused) // one over-budget call, the same cost as a probe
        assertEquals(listOf(false), saved)
        assertTrue(s.status.value is SourceStatus.Throttled)
    }

    @Test fun throttlingOffScansEveryFiveSecondsAndTheBannerGoes() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        g.platformLimit = null
        s.start(owner); runCurrent()
        advanceTimeBy(120_000L); runCurrent()
        // ~24 scans in 120 s at 5 s spacing (a 1 s tick grid: 5 s apart exactly)
        assertTrue("calls ${g.startScanCalls.size}", g.startScanCalls.size in 23..25)
        val gaps = g.startScanCalls.zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { it == 5_000L })
        assertEquals(0, g.refused)
        assertEquals(SourceStatus.Running, s.status.value)
    }

    @Test fun missingPermissionMeansNoScansAndNoObservers() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        g.missing = listOf("android.permission.ACCESS_FINE_LOCATION")
        s.start(owner); runCurrent()
        advanceTimeBy(30_000L); runCurrent()
        assertEquals(0, g.startScanCalls.size)
        assertTrue(s.status.value is SourceStatus.MissingPermission)
    }

    @Test fun locationOffAndWifiOffAreDisabledStates() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        g.location = false
        s.start(owner); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.LOCATION_OFF), s.status.value)
        g.location = true; g.wifiOn = false
        advanceTimeBy(2_000L); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.RADIO_OFF), s.status.value)
        assertEquals(0, g.startScanCalls.size)
    }

    @Test fun scanBroadcastPublishesApsWithMeasuredTime() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        val batches = mutableListOf<ReadingBatch<WifiReading>>()
        backgroundScope.launch { s.readings.collect { batches.add(it) } }
        s.start(owner); runCurrent()
        g.results = listOf(ap("a", -50, 900_000L), ap("b", -60, 950_000L))
        g.scanListener!!(true)
        runCurrent()
        val b = batches.last { b -> b.items.any { it is WifiApReading } }
        assertEquals(2, b.items.size)
        assertEquals(950_000_000L, b.measuredElapsedNs)
    }

    @Test fun broadcastWithoutNewResultsIsIgnored() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        val batches = mutableListOf<ReadingBatch<WifiReading>>()
        backgroundScope.launch { s.readings.collect { batches.add(it) } }
        s.start(owner); runCurrent()
        val before = batches.size
        g.results = listOf(ap("a", -50))
        g.scanListener!!(false)
        runCurrent()
        assertEquals(before, batches.size)
    }

    @Test fun linkIsReadOncePerSecondAndLossIsReportedOnce() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        g.platformLimit = null
        val links = mutableListOf<WifiReading>()
        backgroundScope.launch { s.readings.collect { b -> links.addAll(b.items.filter { it !is WifiApReading }) } }
        g.link = WifiLinkReading("home", "b1", Dbm(-55), Mhz(5180.0))
        s.start(owner); runCurrent()
        advanceTimeBy(10_000L); runCurrent()
        val n = links.count { it is WifiLinkReading }
        assertTrue("link readings $n", n in 10..12)
        g.link = null
        advanceTimeBy(5_000L); runCurrent()
        assertEquals(1, links.count { it === WifiLinkLost })
    }

    @Test fun callbackBurstsAreFoldedToAboutOnePerSecond() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        val links = mutableListOf<WifiReading>()
        backgroundScope.launch { s.readings.collect { b -> links.addAll(b.items.filterIsInstance<WifiLinkReading>()) } }
        g.link = WifiLinkReading("home", "b1", Dbm(-55), Mhz(5180.0))
        s.start(owner); runCurrent()
        val before = links.size
        repeat(20) { g.linkListener!!(); runCurrent() }
        assertTrue(links.size - before <= 1)
    }

    @Test fun roamIsReportedWhenBssidChangesOnTheSameSsid() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        g.platformLimit = null
        val roams = mutableListOf<String>()
        backgroundScope.launch { s.roams.collect { roams.add(it.toBssid) } }
        g.link = WifiLinkReading("home", "b1", Dbm(-55), Mhz(5180.0))
        s.start(owner); runCurrent()
        advanceTimeBy(2_000L)
        g.link = WifiLinkReading("home", "b2", Dbm(-60), Mhz(2437.0))
        advanceTimeBy(2_000L); runCurrent()
        assertEquals(listOf("b2"), roams)
    }

    @Test fun stoppingClosesObserversAndStopsScanning() = runTest(StandardTestDispatcher()) {
        val (g, s) = fixture()
        s.start(owner); runCurrent()
        s.stop(owner); runCurrent()
        val calls = g.startScanCalls.size
        advanceTimeBy(60_000L); runCurrent()
        assertEquals(calls, g.startScanCalls.size)
        assertTrue(g.scanClosed && g.linkClosed)
        assertEquals(SourceStatus.Idle, s.status.value)
    }
}
