package com.rfwalker.app.radio.ble

import com.rfwalker.core.model.GattCharReading
import com.rfwalker.core.model.GattPhase
import com.rfwalker.core.model.GattServiceReading
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun u(n: Int) = "0000%04x-0000-1000-8000-00805f9b34fb".format(n)

private class FakeHandle : GattHandle {
    val ops = mutableListOf<String>()
    var closes = 0
    override fun discoverServices(): Boolean { ops += "discover"; return true }
    override fun read(serviceInstance: Int, charInstance: Int): Boolean { ops += "read $serviceInstance/$charInstance"; return true }
    override fun readRssi(): Boolean { ops += "rssi"; return true }
    override fun requestMtu(mtuBytes: Int): Boolean { ops += "mtu$mtuBytes"; return true }
    override fun readPhy(): Boolean { ops += "phy"; return true }
    override fun close() { closes++ }
}

private class FakeGatt : GattGateway {
    val handles = mutableListOf<FakeHandle>()
    val listeners = mutableListOf<GattListener>()
    val handle get() = handles.last()
    val listener get() = listeners.last()
    override fun connect(address: String, addressType: Int?, listener: GattListener): GattHandle {
        listeners += listener
        return FakeHandle().also { handles += it }
    }
}

private fun ch(svc: Int, sInst: Int, uuid: Int, inst: Int, props: Int) = GattCharReading(u(svc), sInst, u(uuid), inst, props, 0, null, null, null)

/** Battery (svc 1, level char 2), Device Information (svc 5, manufacturer char 6), vendor (svc 8, char 9 readable). */
private val SERVICES = listOf(
    GattServiceReading(u(0x180F), 1, true, listOf(ch(0x180F, 1, 0x2A19, 2, 0x12))),
    GattServiceReading(u(0x180A), 5, true, listOf(ch(0x180A, 5, 0x2A29, 6, 0x02))),
    GattServiceReading("0000ffe0-0000-1000-8000-00805f9b34fc", 8, true,
        listOf(GattCharReading("0000ffe0-0000-1000-8000-00805f9b34fc", 8, "0000ffe1-0000-1000-8000-00805f9b34fc", 9, 0x02, 0, null, null, null))),
)

class GattControllerTest {
    private var now = 0L
    private val g = FakeGatt()
    private val c = GattController({ now })

    /** Connects and completes MTU + discovery + PHY, leaving the first auto-read in flight. */
    private fun connected() {
        c.connect(g, "AA:BB", 1)
        g.listener.onConnection(0, true)
        g.listener.onMtu(0, 247)
        g.listener.onServices(0, SERVICES)
        g.listener.onPhy(0, 2, 2)
    }

    @Test fun connectRunsMtuThenDiscoverThenPhyThenAutoReads() {
        connected()
        g.listener.onRead(1, 2, 0, byteArrayOf(87))
        g.listener.onRead(5, 6, 0, "ACME".toByteArray())
        assertEquals(listOf("mtu517", "discover", "phy", "read 1/2", "read 5/6"), g.handle.ops)
        val s = c.state.value
        assertEquals(GattPhase.CONNECTED, s.phase)
        assertEquals(247, s.mtuBytes)
        assertEquals(2, s.txPhy)
        assertArrayEquals(byteArrayOf(87), s.services[0].characteristics[0].value)
        assertNull(s.services[2].characteristics[0].value) // vendor char: on tap only
    }

    @Test fun oneOperationInFlight() {
        connected()
        assertEquals("read 1/2", g.handle.ops.last())
        c.read(8, 9)
        assertEquals("read 1/2", g.handle.ops.last()) // queued, not issued
        g.listener.onRead(1, 2, 0, byteArrayOf(1))
        assertEquals("read 5/6", g.handle.ops.last())
        g.listener.onRead(5, 6, 0, byteArrayOf(1))
        assertEquals("read 8/9", g.handle.ops.last())
    }

    @Test fun rssiTickSkippedWhileBusyAndNeverDoubled() {
        connected()
        c.tickRssi(); c.tickRssi()
        assertEquals(0, g.handle.ops.count { it == "rssi" })
        g.listener.onRead(1, 2, 0, byteArrayOf(1))
        g.listener.onRead(5, 6, 0, byteArrayOf(1))
        c.tickRssi(); c.tickRssi()
        assertEquals(1, g.handle.ops.count { it == "rssi" })
        now = 1_000_000_000L
        g.listener.onRssi(0, -61)
        assertEquals(-61, c.state.value.rssiDbm?.value)
        assertEquals(1, c.state.value.rssiHistory.size)
        c.tickRssi()
        assertEquals(2, g.handle.ops.count { it == "rssi" })
    }

    @Test fun status133OnConnectFailsAndClosesOnce() {
        c.connect(g, "AA:BB", null)
        g.listener.onConnection(133, false)
        assertEquals(GattPhase.FAILED, c.state.value.phase)
        assertTrue(c.state.value.message!!.contains("GATT error (133)"))
        assertEquals(1, g.handle.closes)
        c.disconnect()
        assertEquals(1, g.handle.closes)
    }

    @Test fun reconnectAfterFailureUsesANewHandle() {
        c.connect(g, "AA:BB", null)
        g.listener.onConnection(133, false)
        c.connect(g, "AA:BB", null)
        assertEquals(2, g.handles.size)
        assertEquals(GattPhase.CONNECTING, c.state.value.phase)
    }

    @Test fun disconnectStatus8KeepsValuesAndClearsQueue() {
        connected()
        g.listener.onRead(1, 2, 0, byteArrayOf(50))
        c.read(8, 9)
        g.listener.onConnection(8, false)
        val s = c.state.value
        assertEquals(GattPhase.DISCONNECTED, s.phase)
        assertEquals("Disconnected: connection timeout (8)", s.message)
        assertArrayEquals(byteArrayOf(50), s.services[0].characteristics[0].value)
        assertFalse(s.services.flatMap { it.characteristics }.any { it.reading })
        assertEquals(1, g.handle.closes)
        assertFalse("read 8/9" in g.handle.ops)
    }

    @Test fun remoteDisconnectStatusZero() {
        connected()
        g.listener.onConnection(0, false)
        val s = c.state.value
        assertEquals(GattPhase.DISCONNECTED, s.phase)
        assertEquals("Disconnected: link closed, no error (0)", s.message)
        assertEquals(0, s.lastStatus)
    }

    @Test fun lateCallbacksAfterDisconnectIgnored() {
        connected()
        val old = g.listener
        c.disconnect()
        old.onRead(1, 2, 0, byteArrayOf(9))
        old.onRssi(0, -40)
        old.onConnection(0, true)
        val s = c.state.value
        assertEquals(GattPhase.DISCONNECTED, s.phase)
        assertNull(s.services[0].characteristics[0].value)
        assertNull(s.rssiDbm)
    }

    @Test fun protectedReadShowsNeedsPairingWithoutRetry() {
        connected()
        g.listener.onRead(1, 2, 5, null)
        val r = c.state.value.services[0].characteristics[0]
        assertEquals(5, r.readStatus)
        assertNull(r.value)
        assertFalse(r.reading)
        assertEquals(1, g.handle.ops.count { it == "read 1/2" })
    }

    @Test fun operationWithoutAnswerIsDroppedAfterFiveSeconds() {
        connected() // read 1/2 in flight at t = 0
        now = 4_000_000_000L
        c.tickRssi()
        assertEquals("read 1/2", g.handle.ops.last())
        now = 6_000_000_000L
        c.tickRssi()
        assertEquals("read 5/6", g.handle.ops.last()) // the stuck read was given up, the queue moves on
        val r = c.state.value.services[0].characteristics[0]
        assertFalse(r.reading)
        assertNull(r.value)
        g.listener.onRead(1, 2, 0, byteArrayOf(1)) // a very late answer changes nothing
        assertNull(c.state.value.services[0].characteristics[0].value)
    }

    @Test fun connectTimeoutClosesHandle() {
        c.connect(g, "AA:BB", null)
        c.onConnectTimeout()
        assertEquals(GattPhase.FAILED, c.state.value.phase)
        assertTrue(c.state.value.message!!.contains("connection timeout"))
        assertEquals(1, g.handle.closes)
    }

    @Test fun connectTimeoutIgnoredOnceConnected() {
        connected()
        c.onConnectTimeout()
        assertEquals(GattPhase.CONNECTED, c.state.value.phase)
        assertEquals(0, g.handle.closes)
    }

    @Test fun bluetoothOffEndsConnection() {
        connected()
        g.listener.onConnection(22, false)
        assertEquals(GattPhase.DISCONNECTED, c.state.value.phase)
        assertEquals(1, g.handle.closes)
    }

    @Test fun connectThrowingFailsWithMessage() {
        val bad = object : GattGateway {
            override fun connect(address: String, addressType: Int?, listener: GattListener): GattHandle = throw IllegalStateException("Bluetooth is off")
        }
        c.connect(bad, "AA:BB", null)
        assertEquals(GattPhase.FAILED, c.state.value.phase)
        assertEquals("Failed: Bluetooth is off", c.state.value.message)
    }
}
