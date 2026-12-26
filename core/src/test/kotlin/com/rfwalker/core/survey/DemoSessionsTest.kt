package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSessionsTest {
    private val s = 1_000_000_000L
    private fun spot(name: String) = DemoSessions.SPOTS.single { it.name == name }

    @Test fun eightSpotsDistinctNames() {
        assertEquals(
            listOf("Kitchen window", "Bedroom", "Hallway", "Basement", "Balcony", "Office desk", "Car", "Short test"),
            DemoSessions.SPOTS.map { it.name },
        )
    }

    @Test fun deterministicForSeed() {
        val a = DemoSessions.rows(spot("Bedroom"), 7)
        assertEquals(a, DemoSessions.rows(spot("Bedroom"), 7))
        assertTrue(a != DemoSessions.rows(spot("Bedroom"), 8))
    }

    @Test fun oneSamplePerSimPerSecond() {
        val sp = spot("Kitchen window")
        val r = DemoSessions.rows(sp, 1)
        assertEquals(setOf(1, 2), r.cellSamples.keys)
        for ((_, list) in r.cellSamples) assertEquals((0 until sp.lengthS).map { it * s }, list.map { it.elapsedNs })
        val sim1Primary = r.readings.filter { it.targetKey == "CELL:SIM1" && it.metric == "LTE.RSRP" }
        assertEquals(sp.lengthS, sim1Primary.size)
        assertEquals(sp.lengthS, r.readings.count { it.targetKey == "WIFI:CONNECTED" && it.metric == "WIFI.RSSI" })
    }

    @Test fun carHasNoSim2() {
        assertEquals(setOf(1), DemoSessions.rows(spot("Car"), 1).cellSamples.keys)
        assertTrue(DemoSessions.rows(spot("Car"), 1).readings.none { it.targetKey == "CELL:SIM2" })
    }

    @Test fun basementHasNoServiceSamples() {
        val sim1 = DemoSessions.rows(spot("Basement"), 1).cellSamples.getValue(1)
        assertEquals(26, sim1.count { it.rat == null })
        assertTrue(sim1.filter { it.elapsedNs in 20 * s..45 * s }.all { it.rat == null })
    }

    @Test fun noReadingDuringNoService() {
        val r = DemoSessions.rows(spot("Basement"), 1)
        assertTrue(r.readings.none { it.targetKey == "CELL:SIM1" && it.offsetNs in 20 * s..45 * s })
    }

    @Test fun hallwayFallsToUmtsAt40s() {
        val sim1 = DemoSessions.rows(spot("Hallway"), 1).cellSamples.getValue(1)
        assertEquals(Rat.LTE, sim1.single { it.elapsedNs == 39 * s }.rat)
        assertEquals(Rat.UMTS, sim1.single { it.elapsedNs == 40 * s }.rat)
        val flags = Flags.of(emptyList(), mapOf(1 to sim1), null, -80.0, 0, com.rfwalker.core.quality.ThresholdSet.DEFAULTS.quality())
        assertTrue(flags.any { it is SessionFlag.FellToLegacy })
    }

    @Test fun eventsFromRatChanges() {
        val hall = DemoSessions.rows(spot("Hallway"), 1).events
        assertEquals(listOf(40 * s to EventType.MODE_CHANGE, 50 * s to EventType.MODE_CHANGE), hall)
        val base = DemoSessions.rows(spot("Basement"), 1).events
        assertEquals(listOf(20 * s to EventType.SERVICE_LOST, 46 * s to EventType.SERVICE_REGAINED), base)
        assertTrue(DemoSessions.rows(spot("Bedroom"), 1).events.isEmpty())
    }

    @Test fun shortTestIsInsufficient() {
        val r = DemoSessions.rows(spot("Short test"), 1)
        val v = r.readings.filter { it.targetKey == "CELL:SIM1" && it.metric == "LTE.RSRP" }.map { it.value }
        assertTrue(SurveyStats.of(v).insufficient)
    }

    @Test fun markersOnTwoSpots() {
        assertEquals(listOf(10 to "kettle on", 25 to "door closed"), spot("Kitchen window").markers)
        assertEquals(listOf(40 to "stairs"), spot("Hallway").markers)
        assertEquals(2, DemoSessions.SPOTS.count { it.markers.isNotEmpty() })
        assertNull(spot("Car").sim2)
    }
}
