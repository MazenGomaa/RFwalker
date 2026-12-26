package com.rfwalker.core.export

import com.rfwalker.core.format.JsonText
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportMetaTest {
    private val cairo = ZoneId.of("Africa/Cairo")
    private val at = 1_795_600_320_000L // exported wall time, fixed below via computed expectation

    private fun session(name: String, id: Long = 1) = ExportSession(
        id, name, "n", "LOG", 1_764_000_000_000L, 1_000L, null, null, null, false, "cellular", "SM", "17",
        null, null, "{\"a\":1}", null,
    )

    private fun stamp(): Long = java.time.ZonedDateTime.of(2026, 11, 24, 10, 12, 0, 0, cairo).toInstant().toEpochMilli()

    @Test fun baseNameSingle() {
        assertEquals("rfwalker_Log-09-25_20261124-1012", ExportNames.baseName(listOf(session("Log 09:25")), stamp(), cairo))
        assertEquals("rfwalker_session_20261124-1012", ExportNames.baseName(listOf(session("مقهى")), stamp(), cairo))
        val long = ExportNames.baseName(listOf(session("a".repeat(60))), stamp(), cairo)
        assertEquals("rfwalker_" + "a".repeat(40) + "_20261124-1012", long)
        assertEquals(
            "rfwalker_sessions_20261124-1012",
            ExportNames.baseName(listOf(session("x"), session("y", 2)), stamp(), cairo),
        )
    }

    @Test fun sessionsJsonParsesBack() {
        val json = ExportJson.sessionsJson(
            listOf(session("Log, \"A\"")),
            listOf(MarkerRow(1, 1, 1, 5, 1_764_000_001_000L, "m")),
            listOf(StatRow(1, 1, "k", "rsrp", "dBm", 3, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, "{\"x\":2}")),
            "1.0", stamp(), cairo, false,
        )
        val top = JsonText.parseObject(json)
        assertNotNull(top)
        assertEquals(false, top!!["positions_included"])
        val s = (top["sessions"] as List<*>)[0] as Map<*, *>
        assertEquals("Log, \"A\"", s["name"])
        assertTrue(s["settings"] is Map<*, *>)
        assertNull(s["end_wall_iso"])
        assertEquals(1, (s["markers"] as List<*>).size)
        assertTrue(((s["stats"] as List<*>)[0] as Map<*, *>)["extra"] is Map<*, *>)
    }

    @Test fun settingsKeptRawWhenNotJson() {
        val bad = session("x").copy(settingsSnapshotJson = "oops")
        val top = JsonText.parseObject(ExportJson.sessionsJson(listOf(bad), emptyList(), emptyList(), "1", stamp(), cairo, false))!!
        assertEquals("oops", ((top["sessions"] as List<*>)[0] as Map<*, *>)["settings"])
    }

    @Test fun readmeDocumentsEveryColumn() {
        val counts = ExportTable.entries.associateWith { 5L }
        val off = ExportReadme.text("1.0", stamp(), cairo, false, counts)
        ExportTable.entries.filter { it != ExportTable.CELLS_RAW }.forEach { t ->
            ExportColumns.header(t).forEach { col -> assertTrue("$col missing", off.contains(col)) }
        }
        assertTrue(off.contains("not included"))
        assertFalse(off.contains("gnss_fixes.csv:"))
        assertTrue(ExportReadme.text("1.0", stamp(), cairo, true, counts).contains("gnss_fixes.csv:"))
        assertTrue(off.contains("readings.csv: 5 rows"))
        assertTrue(off.contains("_derived"))
    }
}
