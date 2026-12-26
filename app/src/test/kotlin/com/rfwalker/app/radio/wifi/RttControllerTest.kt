package com.rfwalker.app.radio.wifi

import com.rfwalker.core.model.RttResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeRttGateway : RttGateway {
    var available = true
    var max = 10
    var fail: String? = null
    var throwIt: RuntimeException? = null
    val requests = mutableListOf<List<String>>()
    override fun isAvailable() = available
    override fun maxPeers() = max
    override suspend fun range(bssids: List<String>): RttOutcome {
        requests += bssids
        throwIt?.let { throw it }
        fail?.let { return RttOutcome.Failed(it) }
        return RttOutcome.Results(bssids.map { RttResult(it, RttResult.STATUS_SUCCESS, 2500, 300, -55, 8, 8, 0, 0) })
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RttControllerTest {
    private fun TestScope.controller() = RttController(backgroundScope)

    @Test fun unavailable_neverRanges() = runTest {
        val g = FakeRttGateway().apply { available = false }
        val c = controller()
        c.start(g) { listOf("a") }
        runCurrent()
        assertFalse(c.state.value.running)
        assertEquals(false, c.state.value.available)
        assertNotNull(c.state.value.message)
        assertTrue(g.requests.isEmpty())
    }

    @Test fun rangesOncePerSecond_andKeepsResultsPerAp() = runTest {
        val g = FakeRttGateway()
        val c = controller()
        c.start(g) { listOf("a", "b") }
        runCurrent()
        advanceTimeBy(3_500); runCurrent()
        assertEquals(4, g.requests.size)
        assertEquals(4, c.state.value.results["a"]?.size)
        assertEquals(4, c.state.value.results["b"]?.size)
        assertTrue(c.state.value.running)
    }

    @Test fun neverAsksForMoreThanMaxPeers() = runTest {
        val g = FakeRttGateway().apply { max = 2 }
        val c = controller()
        c.start(g) { listOf("a", "b", "c", "d") }
        runCurrent()
        assertEquals(listOf("a", "b"), g.requests.single())
    }

    @Test fun noResponders_saysSo_noRequest() = runTest {
        val g = FakeRttGateway()
        val c = controller()
        c.start(g) { emptyList() }
        runCurrent()
        assertEquals(RttController.NO_RESPONDERS, c.state.value.message)
        assertTrue(g.requests.isEmpty())
    }

    @Test fun stop_endsTheLoop() = runTest {
        val g = FakeRttGateway()
        val c = controller()
        c.start(g) { listOf("a") }
        runCurrent()
        c.stop()
        advanceTimeBy(5_000); runCurrent()
        assertEquals(1, g.requests.size)
        assertFalse(c.state.value.running)
    }

    @Test fun failure_isShown_andTheLoopGoesOn() = runTest {
        val g = FakeRttGateway().apply { fail = "ranging failed (code 1)" }
        val c = controller()
        c.start(g) { listOf("a") }
        runCurrent()
        assertEquals("ranging failed (code 1)", c.state.value.message)
        advanceTimeBy(1_100); runCurrent()
        assertEquals(2, g.requests.size)
    }

    @Test fun historyIsCapped() = runTest {
        val g = FakeRttGateway()
        val c = controller()
        c.start(g) { listOf("a") }
        runCurrent()
        advanceTimeBy(100_000); runCurrent()
        assertEquals(RttController.HISTORY, c.state.value.results["a"]?.size)
    }

    @Test fun clear_dropsResults() = runTest {
        val g = FakeRttGateway()
        val c = controller()
        c.start(g) { listOf("a") }
        runCurrent()
        c.stop(); c.clear()
        assertTrue(c.state.value.results.isEmpty())
    }

    @Test fun unexpectedException_isAFailure_notACrash() = runTest {
        val g = FakeRttGateway().apply { throwIt = RuntimeException("system server died") }
        val c = controller()
        c.start(g) { listOf("a") }
        runCurrent()
        assertTrue(c.state.value.message!!.contains("system server died"))
        advanceTimeBy(1_100); runCurrent()
        assertEquals(2, g.requests.size)
    }
}
