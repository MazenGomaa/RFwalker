package com.rfwalker.app.export

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rfwalker.app.data.BleSeenEntity
import com.rfwalker.app.data.CellSnapshotEntity
import com.rfwalker.app.data.EventEntity
import com.rfwalker.app.data.GnssFixEntity
import com.rfwalker.app.data.GnssSatEntity
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.data.MetricStatEntity
import com.rfwalker.app.data.ReadingEntity
import com.rfwalker.app.data.RfWalkerDatabase
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.WifiApEntity
import com.rfwalker.core.export.ExportOptions
import com.rfwalker.core.export.ExportTable
import com.rfwalker.core.export.ZipExporter
import com.rfwalker.core.wifi.OuiTable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomPageSourceTest {
    private lateinit var db: RfWalkerDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RfWalkerDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private fun session(name: String) = SessionEntity(
        name = name, notes = "", kind = "LOG", startWallMs = 1_700_000_000_000L, startElapsedNs = 1L, endWallMs = null,
        endElapsedNs = null, plannedLengthS = null, lowPower = false, enabledSources = "CELLULAR", deviceModel = "SM",
        androidVersion = "17", sim1Operator = null, sim2Operator = null, settingsSnapshotJson = "{}",
    )

    private suspend fun fill(sid: Long, readings: Int) {
        val d = db.readingDao()
        d.insertReadings((1..readings).map {
            ReadingEntity(sessionId = sid, elapsedNs = it.toLong(), measuredElapsedNs = null, wallMs = 1_700_000_000_000L,
                source = "cellular", simSlot = 0, rat = "LTE", targetKey = "k", metric = "rsrp", value = -90.0, unit = "dBm")
        })
        d.insertCellSnapshots((1..2).map {
            CellSnapshotEntity(sessionId = sid, elapsedNs = it.toLong(), measuredElapsedNs = null, wallMs = 0, simSlot = 0,
                registered = true, rat = "LTE", mcc = "602", mnc = "04", area = 1, cellId = 2L, pci = 3, channel = 1300,
                bandwidthKhz = null, rawJson = "{}")
        })
        d.insertWifiAps(listOf(WifiApEntity(sessionId = sid, elapsedNs = 1, measuredElapsedNs = null, wallMs = 0, bssid = "00:11:22:33:44:55",
            ssid = "s", freqMhz = 5180, center0Mhz = 0, center1Mhz = 0, channelWidthCode = 2, standardCode = 6, capabilities = "[ESS]", rssiDbm = -50)))
        d.insertBleSeen(listOf(BleSeenEntity(sessionId = sid, elapsedNs = 1, measuredElapsedNs = null, wallMs = 0, address = "AA", name = null,
            rssiDbm = -60, txPowerDbm = null, companyId = null, advertsInSecond = 1)))
        d.insertGnssSats(listOf(GnssSatEntity(sessionId = sid, elapsedNs = 1, wallMs = 0, constellationCode = 1, svid = 3, cn0DbHz = 30.0,
            usedInFix = true, elevationDeg = 1f, azimuthDeg = 2f, carrierHz = 1.57542e9)))
        d.insertGnssFixes(listOf(GnssFixEntity(sessionId = sid, elapsedNs = 1, wallMs = 0, fixElapsedNs = 1, latitudeDeg = 30.0,
            longitudeDeg = 31.0, accuracyM = 5f)))
        d.insertEvents(listOf(EventEntity(sessionId = sid, elapsedNs = 1, wallMs = 0, type = "t", detailJson = "{}")))
        d.insertMarkers(listOf(MarkerEntity(sessionId = sid, number = 1, elapsedNs = 1, wallMs = 0, note = "m")))
        d.insertStats(listOf(MetricStatEntity(sessionId = sid, targetKey = "k", metric = "rsrp", unit = "dBm", n = 3, median = 1.0,
            mean = 1.0, min = 1.0, max = 1.0, p10 = 1.0, p90 = 1.0, stdev = 0.0, extraJson = null)))
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO cell_sample (sessionId, elapsedNs, wallMs, simSlot, rat, pci, channel, cellId, measuredElapsedNs) " +
                "VALUES ($sid, 1, 0, 0, 'LTE', 3, 1300, 2, NULL)",
        )
    }

    @Test fun exportsOnlySelectedSessions() = runBlocking {
        val s1 = db.sessionDao().insert(session("First"))
        val s2 = db.sessionDao().insert(session("Second"))
        val s3 = db.sessionDao().insert(session("Hidden-one"))
        fill(s1, 4); fill(s2, 3); fill(s3, 5)
        val bos = ByteArrayOutputStream()
        val opts = ExportOptions(true, "1.0", 1_700_000_000_000L, ZoneId.of("UTC"), OuiTable.EMPTY, pageSize = 3)
        val result = ZipExporter(RoomPageSource(db.exportDao(), listOf(s1, s2))).write(bos, opts) {}
        assertEquals(7L, result.rowCounts[ExportTable.READINGS])
        assertEquals(2L, result.rowCounts[ExportTable.GNSS_FIXES])
        val files = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bos.toByteArray())).use { z ->
            while (true) { val e = z.nextEntry ?: break; files[e.name.substringAfter('/')] = String(z.readBytes(), Charsets.UTF_8) }
        }
        assertFalse(files["readings.csv"]!!.contains("Hidden-one"))
        assertFalse(files["sessions.json"]!!.contains("Hidden-one"))
        assertTrue(files["readings.csv"]!!.contains("First"))
        assertEquals(4, files["cells_raw.jsonl"]!!.trimEnd().lines().size)
        assertEquals(3, files["cell_samples.csv"]!!.trimEnd().lines().size)
        assertEquals(3, files["stats.csv"]!!.trimEnd().lines().size)
    }
}
