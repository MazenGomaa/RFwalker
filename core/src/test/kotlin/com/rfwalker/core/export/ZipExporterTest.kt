package com.rfwalker.core.export

import com.rfwalker.core.wifi.OuiTable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FakePageSource(
    private val readings: Int = 12_001,
    private val wifi: Int = 1,
    private val fixes: Int = 3,
) : PageSource {
    var pageCalls = 0
    private val s1 = ExportSession(1, "One", "", "LOG", 1_764_000_000_000L, 0, null, null, null, false, "", "SM", "17", null, null, "{}", null)
    private val s2 = s1.copy(id = 2, name = "Two")

    override suspend fun sessions() = listOf(s1, s2)
    override suspend fun markers() = listOf(MarkerRow(1, 1, 1, 5, 1_764_000_000_000L, "m"))
    override suspend fun stats() = listOf(StatRow(1, 1, "k", "rsrp", "dBm", 3, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, null))

    private fun total(t: ExportTable): Int = when (t) {
        ExportTable.READINGS -> readings
        ExportTable.WIFI -> wifi
        ExportTable.GNSS_FIXES -> fixes
        else -> 1
    }

    override suspend fun count(t: ExportTable): Long =
        if (t == ExportTable.CELLS_RAW) total(ExportTable.CELLS).toLong() else total(t).toLong()

    override suspend fun page(t: ExportTable, afterId: Long, limit: Int): List<ExportRow> {
        pageCalls++
        val kind = if (t == ExportTable.CELLS_RAW) ExportTable.CELLS else t
        val n = total(kind)
        return ((afterId + 1)..n.toLong()).take(limit).map { id -> row(kind, id) }
    }

    private fun row(t: ExportTable, id: Long): ExportRow = when (t) {
        ExportTable.READINGS -> ReadingRow(id, 1, id, null, 1_764_000_000_000L, "cellular", 0, "LTE", "k", "rsrp", -90.0, "dBm")
        ExportTable.CELL_SAMPLES -> CellSampleRow(id, 1, id, 0, 0, "LTE", 1, 1300, 2L, null)
        ExportTable.CELLS -> CellSnapshotRow(id, 1, id, null, 0, 0, true, "LTE", "602", "04", 1, 2L, 3, 1300, null, "{}")
        ExportTable.WIFI -> WifiApRow(id, 1, id, null, 0, "00:11:22:33:44:55", "x", 5180, 0, 0, 2, 6, "[ESS]", -50)
        ExportTable.BLE -> BleSeenRow(id, 1, id, null, 0, "AA", null, -60, null, null, 1)
        ExportTable.GNSS -> GnssSatRow(id, 1, id, 0, 6, 3, 30.0, true, 1f, 2f, 1.17645e9)
        ExportTable.GNSS_FIXES -> GnssFixRow(id, 1, id, 0, id, 30.0, 31.0, 5f)
        ExportTable.EVENTS -> EventRow(id, 1, id, 0, "t", "{}")
        else -> error("not paged: $t")
    }
}

class ZipExporterTest {
    private fun options(positions: Boolean = false, page: Int = 5000) =
        ExportOptions(positions, "1.0", 1_764_000_000_000L, ZoneId.of("UTC"), OuiTable.EMPTY, page)

    private fun unzip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                out[e.name] = z.readBytes()
            }
        }
        return out
    }

    private suspend fun run(source: PageSource, o: ExportOptions, progress: (ExportProgress) -> Unit = {}): Pair<ExportResult, Map<String, ByteArray>> {
        val bos = ByteArrayOutputStream()
        val r = ZipExporter(source).write(bos, o, progress)
        return r to unzip(bos.toByteArray())
    }

    @Test fun entriesInOrderUnderRootFolder() = runTest {
        val (r, files) = run(FakePageSource(), options())
        val base = r.baseName
        assertEquals(
            listOf(
                "sessions.json", "readings.csv", "cell_samples.csv", "cells.csv", "cells_raw.jsonl", "wifi.csv",
                "ble.csv", "gnss.csv", "events.csv", "markers.csv", "stats.csv", "README.txt",
            ).map { "$base/$it" },
            files.keys.toList(),
        )
    }

    @Test fun positionsOnlyWithSwitch() = runTest {
        val (r, on) = run(FakePageSource(), options(positions = true))
        val fixes = String(on["${r.baseName}/gnss_fixes.csv"]!!, Charsets.UTF_8).trimEnd().lines()
        assertEquals(4, fixes.size)
        val (r2, off) = run(FakePageSource(), options(positions = false))
        assertFalse(off.containsKey("${r2.baseName}/gnss_fixes.csv"))
        assertTrue(String(off["${r2.baseName}/README.txt"]!!).contains("not included"))
    }

    @Test fun rowCountsMatch() = runTest {
        val (r, files) = run(FakePageSource(), options())
        val lines = String(files["${r.baseName}/readings.csv"]!!, Charsets.UTF_8).trimEnd().lines()
        assertEquals(12_002, lines.size)
        assertEquals(12_001L, r.rowCounts[ExportTable.READINGS])
    }

    @Test fun emptyTableStillHasHeader() = runTest {
        val (r, files) = run(FakePageSource(wifi = 0), options())
        val expected = Csv.BOM + ExportColumns.header(ExportTable.WIFI).joinToString(",") + Csv.EOL
        assertEquals(expected, String(files["${r.baseName}/wifi.csv"]!!, Charsets.UTF_8))
    }

    @Test fun progressMonotonicAndComplete() = runTest {
        val seen = mutableListOf<ExportProgress>()
        run(FakePageSource(), options()) { seen += it }
        assertTrue(seen.isNotEmpty())
        assertTrue(seen.zipWithNext().all { (a, b) -> b.rowsDone >= a.rowsDone })
        assertEquals(seen.last().rowsTotal, seen.last().rowsDone)
    }

    @Test fun cancelStopsBetweenPages() = runTest {
        val source = FakePageSource()
        var job: Job? = null
        var caught: Throwable? = null
        job = launch {
            try {
                ZipExporter(source).write(ByteArrayOutputStream(), options(page = 100)) { job?.cancel() }
                fail("should have been cancelled")
            } catch (e: CancellationException) {
                caught = e
            }
        }
        job.join()
        assertTrue(caught is CancellationException)
        assertTrue("pages after cancel: ${source.pageCalls}", source.pageCalls <= 2)
    }

    @Test fun csvFilesStartWithBomOthersDoNot() = runTest {
        val (_, files) = run(FakePageSource(), options(positions = true))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        files.forEach { (name, bytes) ->
            val has = bytes.size >= 3 && bytes.copyOf(3).contentEquals(bom)
            if (name.endsWith(".csv")) assertTrue(name, has) else assertFalse(name, has)
        }
    }
}
