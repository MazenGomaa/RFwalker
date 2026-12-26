package com.rfwalker.core.source

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingSourceTest {
    private object R : Reading

    private class Fake(id: SourceId) : BaseRadioSource<R>(id) {
        var running = false
        override fun onStarted() { running = true; setStatus(SourceStatus.Running) }
        override fun onStopped() { running = false }
        fun push(n: Long) = emit(ReadingBatch(n, n, listOf(R)))
    }

    private val ui = SourceOwner("ui")
    private val svc = SourceOwner("service")

    @Test fun startsRealWhenDemoOff() = runTest(UnconfinedTestDispatcher()) {
        val real = Fake(SourceId.WIFI); val demo = Fake(SourceId.WIFI)
        val s = SwitchingSource(SourceId.WIFI, real, demo, MutableStateFlow(false), backgroundScope)
        s.start(ui)
        assertTrue(real.running); assertTrue(!demo.running)
        assertEquals(SourceStatus.Running, s.status.value)
    }

    @Test fun togglingDemoMovesOwnersToTheOtherImplementation() = runTest(UnconfinedTestDispatcher()) {
        val real = Fake(SourceId.WIFI); val demo = Fake(SourceId.WIFI)
        val mode = MutableStateFlow(false)
        val s = SwitchingSource(SourceId.WIFI, real, demo, mode, backgroundScope)
        s.start(ui); s.start(svc)
        mode.value = true
        assertTrue(!real.running); assertTrue(demo.running)
        assertEquals(setOf(ui, svc), demo.owners)
        mode.value = false
        assertTrue(real.running); assertTrue(!demo.running)
        assertEquals(setOf(ui, svc), real.owners)
    }

    @Test fun readingsFollowTheActiveImplementation() = runTest(UnconfinedTestDispatcher()) {
        val real = Fake(SourceId.WIFI); val demo = Fake(SourceId.WIFI)
        val mode = MutableStateFlow(false)
        val s = SwitchingSource(SourceId.WIFI, real, demo, mode, backgroundScope)
        s.start(ui)
        real.push(1)
        assertEquals(1L, s.readings.replayCache.last().elapsedNs)
        mode.value = true
        demo.push(2)
        assertEquals(2L, s.readings.replayCache.last().elapsedNs)
    }

    @Test fun demoReadingDoesNotLingerAfterSwitchingToReal() = runTest(UnconfinedTestDispatcher()) {
        val real = Fake(SourceId.WIFI); val demo = Fake(SourceId.WIFI)
        val mode = MutableStateFlow(true)
        val s = SwitchingSource(SourceId.WIFI, real, demo, mode, backgroundScope)
        s.start(ui)
        demo.push(7)
        assertEquals(1, s.readings.replayCache.size)
        mode.value = false
        assertTrue(s.readings.replayCache.isEmpty())
    }

    @Test fun nothingReplaysAfterTheLastOwnerStops() = runTest(UnconfinedTestDispatcher()) {
        val real = Fake(SourceId.WIFI); val demo = Fake(SourceId.WIFI)
        val s = SwitchingSource(SourceId.WIFI, real, demo, MutableStateFlow(false), backgroundScope)
        s.start(ui)
        real.push(3)
        assertEquals(1, real.readings.replayCache.size)
        s.stop(ui)
        assertTrue(real.readings.replayCache.isEmpty())
    }

    @Test fun ownersThatLeftAreNotRestartedOnSwitch() = runTest(UnconfinedTestDispatcher()) {
        val real = Fake(SourceId.WIFI); val demo = Fake(SourceId.WIFI)
        val mode = MutableStateFlow(false)
        val s = SwitchingSource(SourceId.WIFI, real, demo, mode, backgroundScope)
        s.start(ui); s.stop(ui)
        mode.value = true
        assertTrue(!demo.running)
    }

    @Test fun startsOnDemoWhenModeIsInitiallyOn() = runTest(UnconfinedTestDispatcher()) {
        val real = Fake(SourceId.WIFI); val demo = Fake(SourceId.WIFI)
        val s = SwitchingSource(SourceId.WIFI, real, demo, MutableStateFlow(true), backgroundScope)
        s.start(ui)
        assertTrue(demo.running); assertTrue(!real.running)
    }
}
