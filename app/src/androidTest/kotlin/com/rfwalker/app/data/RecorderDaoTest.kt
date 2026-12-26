package com.rfwalker.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.SessionKind
import com.rfwalker.core.survey.StatInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecorderDaoTest {
    private lateinit var db: RfWalkerDatabase
    private lateinit var dao: RecorderDao

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RfWalkerDatabase::class.java).build()
        dao = db.recorderDao()
    }

    @After fun close() = db.close()

    private suspend fun newSession(name: String = "s", ended: Boolean = false): Long = db.sessionDao().insert(
        SessionEntity(
            name = name, notes = "", kind = SessionKind.LOG.name, startWallMs = 1_000L, startElapsedNs = 1L,
            endWallMs = if (ended) 2_000L else null, endElapsedNs = if (ended) 2L else null, plannedLengthS = null,
            lowPower = false, enabledSources = "CELLULAR", deviceModel = "m", androidVersion = "17", sim1Operator = null,
            sim2Operator = null, settingsSnapshotJson = "{}",
        )
    )

    private fun reading(sid: Long, elapsedNs: Long, wallMs: Long, value: Double = -90.0) = ReadingEntity(
        sessionId = sid, elapsedNs = elapsedNs, measuredElapsedNs = null, wallMs = wallMs, source = "CELLULAR",
        simSlot = 0, rat = "LTE", targetKey = "CELL:SIM1", metric = "LTE.RSRP", value = value, unit = "dBm",
    )

    private fun event(sid: Long, elapsedNs: Long, wallMs: Long) =
        EventEntity(sessionId = sid, elapsedNs = elapsedNs, wallMs = wallMs, type = "pause", detailJson = "{}")

    @Test fun writeSecondStoresEveryList() = runBlocking {
        val sid = newSession()
        dao.writeSecond(
            SecondRows(
                readings = listOf(reading(sid, 1, 1)),
                cellSamples = listOf(CellSampleEntity(sessionId = sid, elapsedNs = 1, wallMs = 1, simSlot = 0, rat = null,
                    pci = null, channel = null, cellId = null)),
                events = listOf(event(sid, 1, 1)),
            )
        )
        val c = db.sessionDao().rowCounts(sid)
        assertEquals(1, c.readings); assertEquals(1, c.events); assertEquals(1, c.cellSamples)
    }

    @Test fun writeSecondIsAtomic() = runBlocking {
        val sid = newSession()
        try {
            dao.writeSecond(SecondRows(readings = listOf(reading(sid, 1, 1)), events = listOf(event(sid + 999, 1, 1))))
            fail("foreign key violation expected")
        } catch (e: Exception) {
            // expected: the event's session does not exist
        }
        assertEquals(0, db.sessionDao().rowCounts(sid).readings)
    }

    @Test fun lastRowTimePicksNewestWall() = runBlocking {
        val sid = newSession()
        // Phone restarted: the newer row has the smaller elapsed time.
        dao.writeSecond(SecondRows(readings = listOf(reading(sid, 9_000_000_000_000L, 1_000L)), events = listOf(event(sid, 1_000_000_000L, 5_000L))))
        assertEquals(RowTime(5_000L, 1_000_000_000L), dao.lastRowTime(sid))
        assertNull(dao.lastRowTime(newSession("empty")))
    }

    @Test fun unfinishedListsOpenSessionsOnly() = runBlocking {
        val open = newSession("open")
        newSession("done", ended = true)
        assertEquals(listOf(open), dao.unfinished().map { it.id })
        dao.endSession(open, 3_000L, 3L, EndReason.STOPPED.name)
        assertTrue(dao.unfinished().isEmpty())
        assertEquals(EndReason.STOPPED.name, db.sessionDao().get(open)!!.endReason)
    }

    @Test fun markersAndStatInputs() = runBlocking {
        val sid = newSession()
        dao.insertMarker(MarkerEntity(sessionId = sid, number = 1, elapsedNs = 1, wallMs = 1, note = null))
        dao.setMarkerNote(sid, 1, "door")
        assertEquals(listOf("door"), dao.markers(sid).first().map { it.note })
        dao.writeSecond(SecondRows(readings = listOf(reading(sid, 1, 1, -95.0))))
        assertEquals(listOf(StatInput("CELL:SIM1", "LTE.RSRP", "dBm", -95.0)), dao.statInputs(sid))
    }
}
