package com.rfwalker.app.radio.gnss

import com.rfwalker.core.model.GnssAntenna
import com.rfwalker.core.model.GnssClockReading
import com.rfwalker.core.model.GnssMeasurementEvent
import com.rfwalker.core.model.GnssPhoneInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GnssMeasurementControllerTest {
    private class FakeGateway(var supported: Boolean = true, var throwSecurity: Boolean = false) : GnssExtrasGateway {
        val requests = mutableListOf<Boolean>()
        val callbacks = mutableListOf<(GnssMeasurementEvent) -> Unit>()
        var open = 0
        override fun startMeasurements(fullTracking: Boolean, onEvent: (GnssMeasurementEvent) -> Unit): AutoCloseable? {
            if (throwSecurity) throw SecurityException("no")
            requests += fullTracking
            if (!supported) return null
            callbacks += onEvent
            open++
            return AutoCloseable { open-- }
        }
        override fun phoneInfo() = GnssPhoneInfo(null, null, emptyList(), emptyList(), null)
        override fun startAntennaInfo(onAntennas: (List<GnssAntenna>) -> Unit): AutoCloseable? = null
        override fun startNmea(onSentence: (com.rfwalker.core.model.NmeaSentence) -> Unit): AutoCloseable? = null
        override fun startNavMessages(onMessage: (com.rfwalker.core.model.NavMessageReading) -> Unit): AutoCloseable? = null
    }

    // ---- stream controller (NMEA / navigation messages) ----

    @Test fun streamControllerThrottlesPublishesAndDropsLateItems() {
        val items = mutableListOf<Int>()
        val c = GnssStreamController<Int, List<Int>>("test", emptyList(), { items += it }, { items.toList() }, { items.clear() }, { now })
        var cb: ((Int) -> Unit)? = null
        var open = 0
        c.start { cb = it; open++; AutoCloseable { open-- } }
        c.start { error("must not register twice") }
        assertTrue(c.state.value.running)
        cb!!(1)                       // first item publishes at once
        now += 100_000_000L; cb!!(2)  // 100 ms later: held back
        assertEquals(listOf(1), c.state.value.data)
        now += 200_000_000L; cb!!(3)  // 300 ms after the first publish
        assertEquals(listOf(1, 2, 3), c.state.value.data)
        val late = cb!!
        c.stop()
        assertEquals(0, open)
        late(4)
        assertEquals(listOf(1, 2, 3), c.state.value.data)
    }

    @Test fun streamControllerReportsUnsupported() {
        val c = GnssStreamController<Int, Unit>("NMEA", Unit, {}, {}, {}, { now })
        c.start { null }
        assertEquals(false, c.state.value.supported)
        assertEquals("This phone does not give NMEA", c.state.value.message)
    }

    private var now = 0L
    private fun event() = GnssMeasurementEvent(now, 0, GnssClockReading(0, 0), emptyList())

    @Test fun startRegistersOnceAndStopRemovesAtOnce() {
        val g = FakeGateway()
        val c = GnssMeasurementController({ now })
        c.start(g); c.start(g)
        assertEquals(1, g.open)
        assertTrue(c.state.value.running)
        c.stop()
        assertEquals(0, g.open)
        assertFalse(c.state.value.running)
    }

    @Test fun eventsAreCountedAndLateCallbacksDropped() {
        val g = FakeGateway()
        val c = GnssMeasurementController({ now })
        c.start(g)
        repeat(5) { now += 1_000_000_000L; g.callbacks.last()(event()) }
        assertEquals(5L, c.state.value.events)
        assertEquals(1.0, c.state.value.eventsPerSecond!!, 1e-9)
        val stale = g.callbacks.last()
        c.stop()
        stale(event())
        assertEquals(5L, c.state.value.events)
    }

    @Test fun fullTrackingReRegistersAndResetsOnStop() {
        val g = FakeGateway()
        val c = GnssMeasurementController({ now })
        c.start(g)
        c.setFullTracking(true)
        assertEquals(listOf(false, true), g.requests)
        assertEquals(1, g.open)
        c.stop()
        assertFalse(c.state.value.fullTrackingRequested)
        c.start(g)
        assertEquals(false, g.requests.last())
    }

    @Test fun unsupportedAndRefusedGiveAMessage() {
        val c = GnssMeasurementController({ now })
        c.start(FakeGateway(supported = false))
        assertEquals(false, c.state.value.supported)
        assertEquals(GnssMeasurementController.UNSUPPORTED, c.state.value.message)
        val c2 = GnssMeasurementController({ now })
        c2.start(FakeGateway(throwSecurity = true))
        assertFalse(c2.state.value.running)
        assertNull(c2.state.value.supported)
    }
}
