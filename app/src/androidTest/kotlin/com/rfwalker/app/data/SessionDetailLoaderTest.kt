package com.rfwalker.app.data

import com.rfwalker.core.quality.ThresholdSet
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rfwalker.core.survey.EventType
import com.rfwalker.core.survey.RatTier
import com.rfwalker.core.survey.SessionKind
import com.rfwalker.core.survey.TargetKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionDetailLoaderTest {
    private lateinit var db: RfWalkerDatabase
    private lateinit var loader: SessionDetailLoader
    private val s = 1_000_000_000L

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RfWalkerDatabase::class.java).build()
        loader = SessionDetailLoader(db, testThresholdHolder())
    }

    @After fun close() = db.close()

    private suspend fun newSession(ended: Boolean = true): Long = db.sessionDao().insert(
        SessionEntity(
            name = "s", notes = "", kind = SessionKind.TIMED.name, startWallMs = 1_000L, startElapsedNs = 0L,
            endWallMs = if (ended) 61_000L else null, endElapsedNs = if (ended) 60 * s else null, plannedLengthS = 60,
            lowPower = false, enabledSources = "CELLULAR,WIFI", deviceModel = "m", androidVersion = "17",
            sim1Operator = null, sim2Operator = null, settingsSnapshotJson = "{}", endReason = if (ended) "COMPLETED" else null,
        )
    )

    private fun reading(sid: Long, t: Long, key: String, metric: String, v: Double, rat: String?) = ReadingEntity(
        sessionId = sid, elapsedNs = t * s, measuredElapsedNs = t * s, wallMs = 1_000 + t * 1000, source = "X",
        simSlot = if (key.startsWith("CELL:SIM")) key.last().digitToInt() - 1 else null, rat = rat, targetKey = key,
        metric = metric, value = v, unit = "dBm",
    )

    private fun sample(sid: Long, t: Long, slot: Int, rat: String?) = CellSampleEntity(
        sessionId = sid, elapsedNs = t * s, wallMs = 1_000 + t * 1000, simSlot = slot, rat = rat, pci = 1, channel = 100,
        cellId = 7, measuredElapsedNs = t * s,
    )

    /** SIM1: 7 s LTE then 3 s NR; SIM2: 10 s LTE (if [withSim2]); Wi-Fi connected: 10 values. */
    private suspend fun fill(sid: Long, withSim2: Boolean = true, sim1Rsrp: Double = -95.0) {
        val rows = SecondRows(
            readings = (0L until 10L).flatMap { t ->
                val sim1 = if (t < 7) reading(sid, t, "CELL:SIM1", "LTE.RSRP", sim1Rsrp, "LTE")
                else reading(sid, t, "CELL:SIM1", "NR.SS_RSRP", -100.0, "NR")
                listOfNotNull(
                    sim1,
                    reading(sid, t, "CELL:SIM1", "LTE.RSRQ", -11.0, "LTE").takeIf { t < 7 },
                    reading(sid, t, "CELL:SIM2", "LTE.RSRP", -85.0, "LTE").takeIf { withSim2 },
                    reading(sid, t, "WIFI:CONNECTED", "WIFI.RSSI", -60.0, null),
                )
            },
            cellSamples = (0L until 10L).flatMap { t ->
                listOfNotNull(sample(sid, t, 0, if (t < 7) "LTE" else "NR"), sample(sid, t, 1, "LTE").takeIf { withSim2 })
            },
        )
        db.recorderDao().writeSecond(rows)
    }

    @Test fun loadsTargetsInOrderWithPrimaryOfMostCommonRat() = runBlocking {
        val sid = newSession()
        fill(sid)
        val d = loader.load(sid, ThresholdSet.DEFAULTS)!!
        assertEquals(
            listOf(TargetKey.CellSim(1), TargetKey.CellSim(2), TargetKey.WifiConnected),
            d.targets.map { it.key },
        )
        val sim1 = d.targets[0]
        assertEquals("LTE.RSRP", sim1.primary!!.metric)
        assertEquals(RatTier.NR_LTE, sim1.tier)
        assertEquals("LTE.RSRQ", sim1.secondary!!.metric)
        assertEquals(10, sim1.cellular!!.samples)
        assertEquals("WIFI.RSSI", d.targets[2].primary!!.metric)
        assertNull(d.targets[2].tier)
        assertEquals(listOf("CELL:SIM1", "CELL:SIM2", "WIFI:CONNECTED"), d.series.map { it.targetKey })
        assertEquals(setOf(1, 2), d.ratSpans.keys)
        assertNotNull(d.simVersus)
        assertEquals(setOf(1, 2), d.gaps.keys)
    }

    @Test fun computesStatsWhenNoneStored() = runBlocking {
        val sid = newSession()
        fill(sid)
        assertEquals(0, db.readingDao().countStats(sid))
        val d = loader.load(sid, ThresholdSet.DEFAULTS)!!
        assertEquals(-95.0, d.targets[0].primary!!.median!!, 1e-9)
        assertEquals(0, db.readingDao().countStats(sid))
    }

    @Test fun usesStoredStatsWhenPresent() = runBlocking {
        val sid = newSession()
        fill(sid)
        db.recorderDao().insertStats(listOf(
            MetricStatEntity(sessionId = sid, targetKey = "CELL:SIM1", metric = "LTE.RSRP", unit = "dBm", n = 9,
                median = -70.0, mean = -70.0, min = -70.0, max = -70.0, p10 = -70.0, p90 = -70.0, stdev = 0.0, extraJson = null),
        ))
        val d = loader.load(sid, ThresholdSet.DEFAULTS)!!
        assertEquals(listOf(TargetKey.CellSim(1)), d.targets.map { it.key })
        assertEquals(-70.0, d.targets[0].primary!!.median!!, 1e-9)
    }

    @Test fun flagsAndPausesLoaded() = runBlocking {
        val sid = newSession()
        fill(sid, sim1Rsrp = -110.0)
        db.recorderDao().insertEvent(EventEntity(sessionId = sid, elapsedNs = 3 * s, wallMs = 0, type = EventType.PAUSE, detailJson = "{}"))
        db.recorderDao().insertEvent(EventEntity(sessionId = sid, elapsedNs = 5 * s, wallMs = 0, type = EventType.RESUME, detailJson = "{}"))
        val d = loader.load(sid, ThresholdSet.DEFAULTS)!!
        assertEquals(listOf(3 * s..5 * s), d.paused)
        assertEquals(2, d.events.size)
        assertTrue(d.flags.any { it.targetKey == "CELL:SIM1" && it.text.startsWith("SIM1 Poor") })
    }

    @Test fun emptySessionLoadsWithNoTargets() = runBlocking {
        val sid = newSession()
        val d = loader.load(sid, ThresholdSet.DEFAULTS)!!
        assertTrue(d.targets.isEmpty())
        assertTrue(d.series.isEmpty())
        assertTrue(d.flags.isEmpty())
        assertNull(d.simVersus)
        assertEquals(0, d.counts.readings)
    }

    @Test fun recordingSessionHasNoStatsYet() = runBlocking {
        val sid = newSession(ended = false)
        fill(sid)
        val d = loader.load(sid, ThresholdSet.DEFAULTS)!!
        assertTrue(d.targets.isEmpty())
        assertFalse(d.series.isEmpty())
    }

    @Test fun missingSessionIsNull() = runBlocking {
        assertNull(loader.load(999, ThresholdSet.DEFAULTS))
    }

    @Test fun compareMissingTargetIsAbsentAndUnranked() = runBlocking {
        val a = newSession(); fill(a)
        val b = newSession(); fill(b, withSim2 = false, sim1Rsrp = -80.0)
        val t = loader.compareInputs(listOf(a, b))
        assertEquals(listOf(a, b), t.sessions.map { it.id })
        assertEquals(listOf(TargetKey.CellSim(1), TargetKey.CellSim(2), TargetKey.WifiConnected), t.columns)
        assertNull(t.cells[b to TargetKey.CellSim(2)])
        assertNotNull(t.cells[a to TargetKey.CellSim(2)])
        val sim2 = t.ranks.getValue(TargetKey.CellSim(2)).associate { it.sessionId to it.rank }
        assertEquals(mapOf(a to 1, b to null), sim2)
        val sim1 = t.ranks.getValue(TargetKey.CellSim(1)).associate { it.sessionId to it.rank }
        assertEquals(mapOf(b to 1, a to 2), sim1)
    }
}
