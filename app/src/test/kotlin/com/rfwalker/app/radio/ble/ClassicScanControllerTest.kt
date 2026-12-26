package com.rfwalker.app.radio.ble

import com.rfwalker.core.model.ClassicDeviceReading
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeClassic : ClassicGateway {
    var starts = 0
    var closes = 0
    var listener: ClassicListener? = null
    var throwOnStart: RuntimeException? = null
    override fun startDiscovery(listener: ClassicListener): AutoCloseable {
        throwOnStart?.let { throw it }
        starts++
        this.listener = listener
        return AutoCloseable { closes++ }
    }
}

class ClassicScanControllerTest {
    private fun dev(a: String) = ClassicDeviceReading(a, "x", Dbm(-70), 0x400, 0x418, 1, 0)

    @Test fun oneRunAtATimeAndFinishCloses() {
        val g = FakeClassic()
        val c = ClassicScanController({ 0L })
        val got = mutableListOf<String>()
        c.start(g) { got += it.address }
        c.start(g) { got += it.address } // ignored while running
        assertEquals(1, g.starts)
        assertTrue(c.state.value.running)
        g.listener!!.onFound(dev("A"))
        g.listener!!.onFinished()
        assertFalse(c.state.value.running)
        assertEquals(1, c.state.value.found)
        assertEquals(listOf("A"), got)
        assertEquals(1, g.closes)
    }

    @Test fun stopCancelsAndLateResultsAreDropped() {
        val g = FakeClassic()
        val c = ClassicScanController({ 0L })
        val got = mutableListOf<String>()
        c.start(g) { got += it.address }
        val old = g.listener!!
        c.stop()
        assertEquals(1, g.closes)
        assertFalse(c.state.value.running)
        old.onFound(dev("late"))
        assertTrue(got.isEmpty())
        c.start(g) { got += it.address }
        assertEquals(2, g.starts)
    }

    @Test fun neverStartsWhileRecording() {
        val g = FakeClassic()
        val c = ClassicScanController({ 0L }, blocked = { true })
        c.start(g) {}
        assertEquals(0, g.starts)
        assertFalse(c.state.value.running)
        assertEquals("Not while recording", c.state.value.message)
    }

    @Test fun startFailureShowsAMessage() {
        val g = FakeClassic().apply { throwOnStart = IllegalStateException("Bluetooth is off") }
        val c = ClassicScanController({ 0L })
        c.start(g) {}
        assertFalse(c.state.value.running)
        assertNotNull(c.state.value.message)
    }
}
