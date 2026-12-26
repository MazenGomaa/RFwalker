package com.rfwalker.core.source

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GatedSourceTest {
    private object R : Reading

    private class Fake : BaseRadioSource<R>(SourceId.GNSS) {
        var starts = 0
        override fun onStarted() { starts++; setStatus(SourceStatus.Running) }
        override fun onStopped() {}
    }

    private val ui = SourceOwner("ui")
    private val svc = SourceOwner("service")

    @Test fun allowedStartsInner() = runTest(UnconfinedTestDispatcher()) {
        val inner = Fake()
        val g = GatedSource(inner, { true }, backgroundScope)
        g.start(ui)
        assertEquals(1, inner.starts)
        assertEquals(SourceStatus.Running, g.status.value)
        g.stop(ui)
        assertTrue(inner.owners.isEmpty())
    }

    @Test fun cutSourceNeverStartsAndSaysNotSupported() = runTest(UnconfinedTestDispatcher()) {
        val inner = Fake()
        val g = GatedSource(inner, { false }, backgroundScope)
        g.start(ui); g.start(svc)
        assertEquals(0, inner.starts)
        assertEquals(SourceStatus.Disabled(DisabledReason.NOT_SUPPORTED), g.status.value)
        g.stop(ui)
        assertEquals(SourceStatus.Disabled(DisabledReason.NOT_SUPPORTED), g.status.value)
        g.stop(svc)
        assertEquals(SourceStatus.Idle, g.status.value)
        assertEquals(0, inner.starts)
    }

    @Test fun allowedIsReadAtEachStart() = runTest(UnconfinedTestDispatcher()) {
        // The first-run check can switch the gate after the registry was built (before any screen starts a source).
        var allowed = false
        val inner = Fake()
        val g = GatedSource(inner, { allowed }, backgroundScope)
        g.start(ui)
        assertEquals(0, inner.starts)
        g.stop(ui)
        allowed = true
        g.start(ui)
        assertEquals(1, inner.starts)
        assertFalse(g.status.value is SourceStatus.Disabled)
    }
}
