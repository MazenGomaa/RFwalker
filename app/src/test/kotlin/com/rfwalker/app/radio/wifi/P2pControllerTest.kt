package com.rfwalker.app.radio.wifi

import com.rfwalker.core.model.P2pPeer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeP2pGateway : P2pGateway {
    var supported = true
    var locationOn = true
    var discoverCalls = 0
    var closed = 0
    var onPeers: ((List<P2pPeer>) -> Unit)? = null
    var onEvent: ((P2pEvent) -> Unit)? = null
    var failInside: String? = null
    override fun isSupported() = supported
    override fun isLocationOn() = locationOn
    override fun discover(onPeers: (List<P2pPeer>) -> Unit, onEvent: (P2pEvent) -> Unit): AutoCloseable {
        discoverCalls++
        this.onPeers = onPeers; this.onEvent = onEvent
        failInside?.let { onEvent(P2pEvent.Failed(it)) }
        return AutoCloseable { closed++ }
    }
}

private fun peer(mac: String) = P2pPeer(mac, "dev $mac", "10-0050F204-5", null, 3, false, true, false, false, false)

@OptIn(ExperimentalCoroutinesApi::class)
class P2pControllerTest {
    private fun TestScope.controller() = P2pController(backgroundScope, { currentTime * 1_000_000 }, { currentTime })

    @Test fun unsupported_neverDiscovers() = runTest {
        val g = FakeP2pGateway().apply { supported = false }
        val c = controller()
        c.scan(g); runCurrent()
        assertEquals(0, g.discoverCalls)
        assertEquals(false, c.state.value.supported)
        assertFalse(c.state.value.scanning)
    }

    @Test fun locationOffSaysSoAndNeverStarts() = runTest {
        val g = FakeP2pGateway().apply { locationOn = false }
        val c = controller()
        c.scan(g); runCurrent()
        assertEquals(0, g.discoverCalls)
        assertFalse(c.state.value.scanning)
        assertEquals("Turn Location on: Wi-Fi Direct needs it to find devices", c.state.value.message)
        // Not a missing feature: the Scan button stays usable and works once Location is on.
        g.locationOn = true
        c.scan(g); runCurrent()
        assertEquals(1, g.discoverCalls)
        assertNull(c.state.value.message)
    }

    @Test fun peersAreCollected_withTimes() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent()
        assertTrue(c.state.value.scanning)
        advanceTimeBy(1_000)
        g.onPeers!!(listOf(peer("a")))
        advanceTimeBy(1_000)
        g.onPeers!!(listOf(peer("a"), peer("b")))
        val peers = c.state.value.peers
        assertEquals(2, peers.size)
        val a = peers.first { it.peer.mac == "a" }
        assertEquals(1_000_000_000L, a.firstSeenNs)
        assertEquals(2_000_000_000L, a.lastSeenNs)
    }

    @Test fun scanStopsByItselfAfterTwoMinutes() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent()
        advanceTimeBy(P2pController.SCAN_MS + 10); runCurrent()
        assertFalse(c.state.value.scanning)
        assertEquals(1, g.closed)
    }

    @Test fun stop_closesDiscovery_keepsPeers() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent()
        g.onPeers!!(listOf(peer("a")))
        c.stop()
        assertEquals(1, g.closed)
        assertFalse(c.state.value.scanning)
        assertEquals(1, c.state.value.peers.size)
        c.stop()
        assertEquals(1, g.closed)
    }

    @Test fun secondScanWhileScanning_isIgnored() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent(); c.scan(g); runCurrent()
        assertEquals(1, g.discoverCalls)
    }

    @Test fun platformStop_endsScan() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent()
        g.onEvent!!(P2pEvent.Started)
        assertTrue(c.state.value.scanning)
        g.onEvent!!(P2pEvent.Stopped)
        assertFalse(c.state.value.scanning)
        assertEquals(1, g.closed)
    }

    @Test fun failure_endsScan_withMessage() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent()
        g.onEvent!!(P2pEvent.Failed("Discovery refused: busy"))
        assertFalse(c.state.value.scanning)
        assertEquals("Discovery refused: busy", c.state.value.message)
        assertEquals(1, g.closed)
    }

    @Test fun peersAfterStop_areIgnored() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent()
        c.stop()
        g.onPeers!!(listOf(peer("late")))
        assertTrue(c.state.value.peers.isEmpty())
    }

    @Test fun clear_dropsPeersAndMessage() = runTest {
        val g = FakeP2pGateway()
        val c = controller()
        c.scan(g); runCurrent()
        g.onPeers!!(listOf(peer("a")))
        c.stop(); c.clear()
        assertTrue(c.state.value.peers.isEmpty())
        assertNull(c.state.value.message)
    }

    @Test fun failureDuringDiscover_isShown_andScanCanRestart() = runTest {
        val g = FakeP2pGateway().apply { failInside = "Wi-Fi Direct could not start" }
        val c = controller()
        c.scan(g); runCurrent()
        assertFalse(c.state.value.scanning)
        assertEquals("Wi-Fi Direct could not start", c.state.value.message)
        assertEquals(1, g.closed)
        g.failInside = null
        c.scan(g); runCurrent()
        assertEquals(2, g.discoverCalls)
        assertTrue(c.state.value.scanning)
    }
}
