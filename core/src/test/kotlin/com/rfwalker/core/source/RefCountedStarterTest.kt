package com.rfwalker.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefCountedStarterTest {
    private var starts = 0
    private var stops = 0
    private val starter = RefCountedStarter({ starts++ }, { stops++ })
    private val ui = SourceOwner("ui")
    private val svc = SourceOwner("service")

    @Test fun firstOwnerStartsOnlyOnce() {
        assertTrue(starter.start(ui))
        assertTrue(starter.start(svc))
        assertEquals(1, starts)
        assertEquals(2, starter.ownerCount)
    }

    @Test fun startingSameOwnerTwiceCountsOnce() {
        assertTrue(starter.start(ui))
        assertFalse(starter.start(ui))
        assertEquals(1, starter.ownerCount)
        assertEquals(1, starts)
    }

    @Test fun lastOwnerLeavingStops() {
        starter.start(ui); starter.start(svc)
        assertTrue(starter.stop(ui))
        assertEquals(0, stops)
        assertTrue(starter.isRunning)
        assertTrue(starter.stop(svc))
        assertEquals(1, stops)
        assertFalse(starter.isRunning)
    }

    @Test fun stoppingUnknownOwnerIsNoOp() {
        assertFalse(starter.stop(ui))
        starter.start(svc)
        assertFalse(starter.stop(ui))
        assertEquals(0, stops)
        assertEquals(1, starter.ownerCount)
    }

    @Test fun canRestartAfterFullStop() {
        starter.start(ui); starter.stop(ui); starter.start(ui)
        assertEquals(2, starts)
        assertEquals(1, stops)
    }
}
