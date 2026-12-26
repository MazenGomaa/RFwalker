package com.rfwalker.app.radio.gnss

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssEngineInfo
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceOwner
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.units.DbHz
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

private class FakeGnssGateway : GnssGateway {
    var missing: List<String> = emptyList()
    var location = true
    var gps = true
    var throwOnStart: RuntimeException? = null
    var starts = 0
    var closes = 0
    var listener: GnssListener? = null

    override fun missingPermissions() = missing
    override fun isLocationEnabled() = location
    override fun hasGps() = gps
    override fun start(listener: GnssListener): AutoCloseable {
        throwOnStart?.let { throw it }
        starts++
        this.listener = listener
        return AutoCloseable { closes++; this.listener = null }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RealGnssSourceTest {
    private val owner = SourceOwner("test")
    private fun sat(svid: Int, cn0: Double, used: Boolean = true) =
        GnssSatReading(svid, Constellation.GPS, DbHz(cn0), used, 40f, 90f, carrierFreqHz = 1575.42e6)

    private fun TestScope.fixture(): Triple<FakeGnssGateway, RealGnssSource, MutableList<ReadingBatch<GnssReading>>> {
        val clock = object : TimeSource {
            override fun elapsedNs() = (1_000L + testScheduler.currentTime) * 1_000_000L
            override fun wallMs() = 1_700_000_000_000L + testScheduler.currentTime
        }
        val g = FakeGnssGateway()
        val s = RealGnssSource(g, clock, backgroundScope)
        val got = mutableListOf<ReadingBatch<GnssReading>>()
        backgroundScope.launch { s.readings.collect { got += it } }
        return Triple(g, s, got)
    }

    @Test fun registersOnceAndEmitsSatellitesFixAndEngine() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        s.start(owner); runCurrent()
        advanceTimeBy(5_000); runCurrent()
        assertEquals(1, g.starts)
        assertTrue(s.isRegistered)
        assertEquals(SourceStatus.Running, s.status.value)

        g.listener!!.onEngine(true)
        g.listener!!.onFirstFix(4200)
        g.listener!!.onFix(GnssFixReading("gps", 1.0, 2.0, 0, 900, horizontalAccuracyM = 3f))
        g.listener!!.onSatellites(listOf(sat(1, 40.0), sat(2, 30.0, used = false)))
        runCurrent()
        val last = got.last().items
        assertEquals(2, last.filterIsInstance<GnssSatReading>().size)
        assertEquals(3f, last.filterIsInstance<GnssFixReading>().single().horizontalAccuracyM)
        assertEquals(GnssEngineInfo(engineRunning = true, ttffMs = 4200, statusCallbacks = 1), last.filterIsInstance<GnssEngineInfo>().single())
    }

    @Test fun fixAloneIsSentWhenNoStatusCame() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        s.start(owner); runCurrent()
        g.listener!!.onFix(GnssFixReading("gps", 1.0, 2.0, 0, 900))
        runCurrent()
        assertEquals(1, got.size)
        assertEquals(900L, got.last().measuredElapsedNs)
        // A status right after, then a fix within 1.5 s: the fix waits for the next status.
        g.listener!!.onSatellites(listOf(sat(1, 40.0))); runCurrent()
        advanceTimeBy(500)
        g.listener!!.onFix(GnssFixReading("gps", 1.0, 2.0, 0, 1_400)); runCurrent()
        assertEquals(2, got.size)
    }

    @Test fun stopRemovesTheRegistrationAtOnce() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        s.start(owner); runCurrent()
        assertEquals(1, g.starts)
        s.stop(owner) // no runCurrent: the close must not wait for the coroutine (no linger)
        assertEquals(1, g.closes)
        assertFalse(s.isRegistered)
        assertEquals(SourceStatus.Idle, s.status.value)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(1, g.starts) // nothing registers again after stop
    }

    @Test fun enterAndLeaveTenTimesLeavesNothingRegistered() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        repeat(10) {
            s.start(owner); runCurrent()
            advanceTimeBy(200)
            s.stop(owner)
        }
        advanceTimeBy(5_000); runCurrent()
        assertEquals(g.starts, g.closes)
        assertFalse(s.isRegistered)
    }

    @Test fun missingPermissionThenGrantedRegistersOnTheNextTick() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        g.missing = listOf("android.permission.ACCESS_FINE_LOCATION")
        s.start(owner); runCurrent()
        assertTrue(s.status.value is SourceStatus.MissingPermission)
        assertEquals(0, g.starts)
        g.missing = emptyList()
        advanceTimeBy(1_100); runCurrent()
        assertEquals(1, g.starts)
        assertEquals(SourceStatus.Running, s.status.value)
    }

    @Test fun locationOffAndNoGpsShowStates() = runTest(StandardTestDispatcher()) {
        val (g, s, _) = fixture()
        g.location = false
        s.start(owner); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.LOCATION_OFF), s.status.value)
        assertEquals(0, g.starts)
        g.location = true; g.gps = false
        advanceTimeBy(1_100); runCurrent()
        assertEquals(SourceStatus.Disabled(DisabledReason.NOT_SUPPORTED), s.status.value)
        assertEquals(0, g.starts)
    }

    @Test fun registrationErrorIsShownAndRetried() = runTest(StandardTestDispatcher()) {
        val (g, s, got) = fixture()
        g.throwOnStart = IllegalStateException("boom")
        s.start(owner); runCurrent()
        assertTrue(s.status.value is SourceStatus.Error)
        g.throwOnStart = null
        advanceTimeBy(1_100); runCurrent()
        assertEquals(1, g.starts)
        assertNull(got.lastOrNull())
    }
}
