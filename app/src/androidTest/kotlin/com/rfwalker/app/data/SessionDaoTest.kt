package com.rfwalker.app.data

import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.survey.SessionKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionDaoTest {
    private lateinit var db: RfWalkerDatabase
    private lateinit var repo: SessionRepository
    private val time = object : TimeSource {
        override fun elapsedNs() = 5_000_000_000L
        override fun wallMs() = 1_700_000_000_000L
    }

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RfWalkerDatabase::class.java).build()
        repo = SessionRepository(db, time, DemoSessionWriter(db, time))
    }

    @After fun close() = db.close()

    private fun session(name: String, startWallMs: Long) = SessionEntity(
        name = name, notes = "", kind = SessionKind.LOG.name, startWallMs = startWallMs, startElapsedNs = 1L,
        endWallMs = null, endElapsedNs = null, plannedLengthS = null, lowPower = false, enabledSources = "CELLULAR,WIFI",
        deviceModel = "SM-S928B", androidVersion = "17", sim1Operator = "we", sim2Operator = "Vodafone",
        settingsSnapshotJson = "{}",
    )

    @Test fun insertListNewestFirst() = runBlocking {
        val dao = db.sessionDao()
        dao.insert(session("old", 1_000L))
        dao.insert(session("new", 3_000L))
        dao.insert(session("mid", 2_000L))
        assertEquals(listOf("new", "mid", "old"), repo.sessions.first().map { it.name })
    }

    @Test fun renameAndNotes() = runBlocking {
        val id = db.sessionDao().insert(session("a", 1L))
        repo.rename(id, "  Café:5G spot  ")
        repo.setNotes(id, "by the window\nsecond line")
        val s = db.sessionDao().get(id)!!
        assertEquals("Café:5G spot", s.name)
        assertEquals("by the window\nsecond line", s.notes)
    }

    @Test fun blankRenameIgnored() = runBlocking {
        val id = db.sessionDao().insert(session("keep", 1L))
        repo.rename(id, "   ")
        assertEquals("keep", db.sessionDao().get(id)!!.name)
    }

    @Test fun demoSessionIsEmptyLog() = runBlocking {
        val id = repo.createEmptyForDemo("Demo 1")
        val s = db.sessionDao().get(id)!!
        assertEquals(SessionKind.LOG.name, s.kind)
        assertEquals(time.wallMs(), s.startWallMs)
        assertEquals(time.wallMs(), s.endWallMs)
        assertEquals(SessionCounts(0, 0, 0, 0, 0, 0, 0), repo.counts(id))
    }

    private suspend fun fillEveryTable(sid: Long) {
        val r = db.readingDao()
        r.insertMarkers(listOf(MarkerEntity(sessionId = sid, number = 1, elapsedNs = 1L, wallMs = 1L, note = null)))
        r.insertStats(listOf(MetricStatEntity(sessionId = sid, targetKey = "CELL:SIM1", metric = "LTE.RSRP", unit = "dBm",
            n = 3, median = -90.0, mean = -90.0, min = -91.0, max = -89.0, p10 = -91.0, p90 = -89.0, stdev = 1.0, extraJson = null)))
        r.insertReadings(listOf(ReadingEntity(sessionId = sid, elapsedNs = 1L, measuredElapsedNs = null, wallMs = 1L,
            source = "CELLULAR", simSlot = 0, rat = "LTE", targetKey = "CELL:SIM1", metric = "LTE.RSRP", value = -90.0, unit = "dBm")))
        r.insertCellSnapshots(listOf(CellSnapshotEntity(sessionId = sid, elapsedNs = 1L, measuredElapsedNs = null, wallMs = 1L,
            simSlot = 0, registered = true, rat = "LTE", mcc = "602", mnc = "01", area = 1, cellId = 2L, pci = 3, channel = 1300,
            bandwidthKhz = null, rawJson = "{}")))
        r.insertWifiAps(listOf(WifiApEntity(sessionId = sid, elapsedNs = 1L, measuredElapsedNs = null, wallMs = 1L,
            bssid = "aa:bb", ssid = "Home", freqMhz = 2412, center0Mhz = 0, center1Mhz = 0, channelWidthCode = 0,
            standardCode = 6, capabilities = "[WPA2-PSK-CCMP]", rssiDbm = -60)))
        r.insertBleSeen(listOf(BleSeenEntity(sessionId = sid, elapsedNs = 1L, measuredElapsedNs = 1L, wallMs = 1L,
            address = "AA:BB:CC:DD:EE:FF", name = null, rssiDbm = -70, txPowerDbm = null, companyId = 76, advertsInSecond = 3)))
        r.insertGnssSats(listOf(GnssSatEntity(sessionId = sid, elapsedNs = 1L, wallMs = 1L, constellationCode = 1, svid = 5,
            cn0DbHz = 30.0, usedInFix = true, elevationDeg = 40f, azimuthDeg = 90f, carrierHz = 1575420000.0)))
        r.insertGnssFixes(listOf(GnssFixEntity(sessionId = sid, elapsedNs = 1L, wallMs = 1L, fixElapsedNs = 1L,
            latitudeDeg = 30.0, longitudeDeg = 31.0, accuracyM = 5f)))
        r.insertEvents(listOf(EventEntity(sessionId = sid, elapsedNs = 1L, wallMs = 1L, type = "PAUSE", detailJson = "{}")))
    }

    @Test fun deleteCascadesEveryTable() = runBlocking {
        val a = db.sessionDao().insert(session("a", 1L))
        val b = db.sessionDao().insert(session("b", 2L))
        fillEveryTable(a); fillEveryTable(b)
        assertEquals(SessionCounts(1, 1, 1, 1, 1, 1, 1), repo.counts(a))
        repo.delete(a)
        assertNull(db.sessionDao().get(a))
        assertEquals(SessionCounts(0, 0, 0, 0, 0, 0, 0), repo.counts(a))
        assertEquals(0, db.readingDao().countStats(a))
        assertEquals(0, db.readingDao().countGnssFixes(a))
        assertEquals(SessionCounts(1, 1, 1, 1, 1, 1, 1), repo.counts(b))
        assertEquals(1, db.readingDao().countStats(b))
        assertEquals(1, db.readingDao().countGnssFixes(b))
    }

    @Test fun readingsOrderedByElapsed() = runBlocking {
        val sid = db.sessionDao().insert(session("a", 1L))
        val rows = listOf(3L, 1L, 2L).map {
            ReadingEntity(sessionId = sid, elapsedNs = it, measuredElapsedNs = null, wallMs = it, source = "WIFI",
                simSlot = null, rat = null, targetKey = "WIFI:CONNECTED", metric = "WIFI.RSSI", value = -50.0, unit = "dBm")
        }
        db.readingDao().insertReadings(rows)
        assertEquals(listOf(1L, 2L, 3L), db.readingDao().readings(sid).map { it.elapsedNs })
    }

    @Test fun deleteBigSession() = runBlocking {
        val sid = db.sessionDao().insert(session("big", 1L))
        val other = db.sessionDao().insert(session("other", 2L))
        fillEveryTable(other)
        db.readingDao().insertReadings((1..10_000).map {
            ReadingEntity(sessionId = sid, elapsedNs = it.toLong(), measuredElapsedNs = null, wallMs = it.toLong(),
                source = "CELLULAR", simSlot = 0, rat = "LTE", targetKey = "CELL:SIM1", metric = "LTE.RSRP", value = -90.0, unit = "dBm")
        })
        db.readingDao().insertBleSeen((1..1_000).map {
            BleSeenEntity(sessionId = sid, elapsedNs = it.toLong(), measuredElapsedNs = null, wallMs = it.toLong(),
                address = "AA:BB:CC:DD:EE:FF", name = null, rssiDbm = -70, txPowerDbm = null, companyId = null, advertsInSecond = 1)
        })
        assertEquals(10_000, repo.counts(sid).readings)
        // The repository must not need the caller to leave the main thread.
        assertNotEquals(Looper.getMainLooper(), Looper.myLooper())
        val t0 = System.nanoTime()
        repo.delete(sid)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("delete took $ms ms", ms < 5_000)
        assertEquals(SessionCounts(0, 0, 0, 0, 0, 0, 0), repo.counts(sid))
        assertEquals(SessionCounts(1, 1, 1, 1, 1, 1, 1), repo.counts(other))
    }
    @Test fun demoSessionsReplaceOnlyDemoRows() = runBlocking {
        val real = db.sessionDao().insert(
            SessionEntity(
                name = "Demo · Kitchen window", notes = "", kind = "TIMED", startWallMs = 1L, startElapsedNs = 1L,
                endWallMs = 2L, endElapsedNs = 2L, plannedLengthS = 30, lowPower = false, enabledSources = "",
                deviceModel = "", androidVersion = "", sim1Operator = null, sim2Operator = null, settingsSnapshotJson = "{}",
            )
        )
        assertEquals(8, repo.createDemoSessions())
        assertEquals(8, repo.createDemoSessions())
        val all = repo.sessions.first()
        assertEquals(9, all.size)
        assertTrue(all.any { it.id == real })
        val demo = all.filter { it.settingsSnapshotJson == DemoSessionWriter.DEMO_SNAPSHOT }
        val kitchen = demo.single { it.name == "Demo · Kitchen window" }
        assertEquals(2, db.sessionDao().rowCounts(kitchen.id).markers)
        val table = SessionDetailLoader(db, testThresholdHolder()).compareInputs(demo.map { it.id })
        assertEquals(8, table.sessions.size)
        val sim1 = table.ranks.getValue(com.rfwalker.core.survey.TargetKey.CellSim(1))
        assertEquals(7, sim1.count { it.rank != null })
        assertTrue(sim1.last().insufficient)
    }
}
