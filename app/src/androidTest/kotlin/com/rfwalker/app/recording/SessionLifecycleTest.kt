package com.rfwalker.app.recording

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rfwalker.app.data.CellSampleEntity
import com.rfwalker.app.data.EventEntity
import com.rfwalker.app.data.ReadingEntity
import com.rfwalker.app.data.RfWalkerDatabase
import com.rfwalker.app.data.SecondRows
import com.rfwalker.app.data.WifiApEntity
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.EXTRAS_METRIC
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.EventType
import com.rfwalker.core.survey.SessionKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionLifecycleTest {
    private lateinit var db: RfWalkerDatabase
    private lateinit var lc: SessionLifecycle
    private val time = object : TimeSource {
        var ns = 1_000_000_000L
        var ms = 1_700_000_000_000L
        override fun elapsedNs() = ns
        override fun wallMs() = ms
    }
    private val s = 1_000_000_000L

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RfWalkerDatabase::class.java).build()
        lc = SessionLifecycle(db, time)
    }

    @After fun close() = db.close()

    private suspend fun create(watched: String = "[]") = lc.create(
        "Kitchen", SessionKind.LOG, null, false, setOf(SourceId.CELLULAR, SourceId.WIFI), "we", "Vodafone",
        """{"demo":false,"watchedSsids":$watched}""",
    )

    private fun reading(sid: Long, at: Long, v: Double, wall: Long = 1L) = ReadingEntity(
        sessionId = sid, elapsedNs = at, measuredElapsedNs = null, wallMs = wall, source = "CELLULAR", simSlot = 0,
        rat = "LTE", targetKey = "CELL:SIM1", metric = "LTE.RSRP", value = v, unit = "dBm",
    )

    private fun sample(sid: Long, at: Long, slot: Int = 0, rat: String? = "LTE", measured: Long? = at) = CellSampleEntity(
        sessionId = sid, elapsedNs = at, wallMs = 1L, simSlot = slot, rat = rat, pci = 1, channel = 1300, cellId = 7L,
        measuredElapsedNs = measured,
    )

    @Test fun createStoresSessionOpen() = runBlocking {
        val id = create()
        val row = db.sessionDao().get(id)!!
        assertEquals("Kitchen", row.name)
        assertEquals("CELLULAR,WIFI", row.enabledSources)
        assertEquals(time.ms, row.startWallMs)
        assertNull(row.endWallMs); assertNull(row.endReason)
    }

    @Test fun finishStoresStatsAndEnd() = runBlocking {
        val id = create("""["Home"]""")
        db.recorderDao().writeSecond(SecondRows(
            readings = listOf(reading(id, 1 * s, -100.0), reading(id, 2 * s, -90.0), reading(id, 3 * s, -95.0)),
            cellSamples = listOf(sample(id, 1 * s), sample(id, 2 * s, rat = null)),
            wifiAps = listOf(-60, -61, -62).map {
                WifiApEntity(sessionId = id, elapsedNs = s, measuredElapsedNs = null, wallMs = 1L, bssid = "bb", ssid = "Home",
                    freqMhz = 2412, center0Mhz = 0, center1Mhz = 0, channelWidthCode = 0, standardCode = 6, capabilities = "",
                    rssiDbm = it)
            },
        ))
        val stats = lc.finish(id, EndReason.STOPPED, 1_700_000_100_000L, 100 * s)
        val rsrp = stats.single { it.metric == "LTE.RSRP" }
        assertEquals(-95.0, rsrp.median!!, 1e-9); assertEquals(3, rsrp.n)
        val extras = stats.filter { it.metric == EXTRAS_METRIC }.map { it.targetKey }.toSet()
        assertEquals(setOf("CELL:SIM1", "WIFI:SSID:Home"), extras)
        val row = db.sessionDao().get(id)!!
        assertEquals(1_700_000_100_000L, row.endWallMs); assertEquals(EndReason.STOPPED.name, row.endReason)
    }

    @Test fun finishIsIdempotent() = runBlocking {
        val id = create()
        db.recorderDao().writeSecond(SecondRows(readings = listOf(reading(id, s, -90.0))))
        lc.finish(id, EndReason.STOPPED, 5L, 5L)
        lc.finish(id, EndReason.STOPPED, 5L, 5L)
        assertEquals(1, db.recorderDao().stats(id).size)
    }

    @Test fun cancelRemovesEverything() = runBlocking {
        val id = create()
        db.recorderDao().writeSecond(SecondRows(readings = listOf(reading(id, s, -90.0))))
        lc.cancel(id)
        assertNull(db.sessionDao().get(id))
        assertEquals(0, db.sessionDao().rowCounts(id).readings)
    }

    @Test fun recoveryUsesNewestWallClockRow() = runBlocking {
        val id = create()
        // The phone restarted: elapsed time went back to near 0 while the wall clock moved on.
        db.recorderDao().writeSecond(SecondRows(readings = listOf(reading(id, 9_000 * s, -90.0, wall = 1_000L), reading(id, 1 * s, -91.0, wall = 5_000L))))
        assertEquals(1, lc.recoverInterrupted(skipId = null))
        val row = db.sessionDao().get(id)!!
        assertEquals(5_000L, row.endWallMs); assertEquals(1 * s, row.endElapsedNs)
        assertEquals(EndReason.INTERRUPTED.name, row.endReason)
        assertEquals(1, db.recorderDao().events(id, listOf(EventType.INTERRUPTED)).size)
        assertTrue(db.recorderDao().stats(id).any { it.metric == "LTE.RSRP" })
    }

    @Test fun recoveryWithoutRowsEndsAtStart() = runBlocking {
        val id = create()
        lc.recoverInterrupted(skipId = null)
        val row = db.sessionDao().get(id)!!
        assertEquals(row.startWallMs, row.endWallMs); assertEquals(row.startElapsedNs, row.endElapsedNs)
    }

    @Test fun recoverySkipsActiveSession() = runBlocking {
        val active = create()
        val old = create()
        assertEquals(1, lc.recoverInterrupted(skipId = active))
        assertNull(db.sessionDao().get(active)!!.endWallMs)
        assertEquals(EndReason.INTERRUPTED.name, db.sessionDao().get(old)!!.endReason)
    }

    @Test fun recoverySkipsSessionsStartedAfterProcessStart() = runBlocking {
        val old = create()
        time.ms += 10_000
        val fresh = create() // started by the owner while recovery was still running
        assertEquals(1, lc.recoverInterrupted(skipId = null, startedBeforeWallMs = time.ms - 5_000))
        assertEquals(EndReason.INTERRUPTED.name, db.sessionDao().get(old)!!.endReason)
        assertNull(db.sessionDao().get(fresh)!!.endWallMs)
    }

    @Test fun gapReportPerSim() = runBlocking {
        val id = create()
        // SIM1: one sample per second, measured at 0, 2, 4, 30, 32 s; SIM2 measured at 30 and 42 s.
        val sim1 = listOf(0L, 1L, 2L, 3L, 4L, 30L, 31L, 32L).map { sample(id, it * s, measured = (it - it % 2) * s) }
        db.recorderDao().writeSecond(SecondRows(
            cellSamples = sim1 + listOf(30L, 42L).map { sample(id, it * s, slot = 1) },
            events = listOf(
                EventEntity(sessionId = id, elapsedNs = 5 * s, wallMs = 1L, type = EventType.PAUSE, detailJson = "{}"),
                EventEntity(sessionId = id, elapsedNs = 29 * s, wallMs = 1L, type = EventType.RESUME, detailJson = "{}"),
            ),
        ))
        val g = lc.gapReport(id)
        assertEquals(2.0, g.getValue(1).maxGapS!!, 1e-9)
        assertEquals(5, g.getValue(1).samples)
        assertEquals(12.0, g.getValue(2).maxGapS!!, 1e-9)
    }
}
