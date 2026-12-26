package com.rfwalker.core.export

import com.rfwalker.core.wifi.OuiTable
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Where the exporter reads rows from. `CELLS_RAW` pages are the `CELLS` pages. */
interface PageSource {
    suspend fun sessions(): List<ExportSession>
    suspend fun markers(): List<MarkerRow>
    suspend fun stats(): List<StatRow>
    suspend fun count(t: ExportTable): Long
    suspend fun page(t: ExportTable, afterId: Long, limit: Int): List<ExportRow>
}

data class ExportOptions(
    val includePositions: Boolean,
    val appVersion: String,
    val exportedWallMs: Long,
    val zone: ZoneId,
    val oui: OuiTable,
    val pageSize: Int = 5000,
    val zipLevel: Int = 6,
)

data class ExportProgress(val file: String, val rowsDone: Long, val rowsTotal: Long)

data class ExportResult(val baseName: String, val rowCounts: Map<ExportTable, Long>)

class ZipExporter(private val source: PageSource) {
    /** Writes the ZIP to [out] and finishes it; [out] stays open. Cancellable between pages. */
    suspend fun write(out: OutputStream, options: ExportOptions, onProgress: (ExportProgress) -> Unit): ExportResult {
        val sessions = source.sessions()
        val markers = source.markers()
        val stats = source.stats()
        val ctx = ExportContext(sessions.associateBy { it.id }, options.zone, options.oui)
        val base = ExportNames.baseName(sessions, options.exportedWallMs, options.zone)

        val paged = listOf(
            ExportTable.READINGS, ExportTable.CELL_SAMPLES, ExportTable.CELLS, ExportTable.CELLS_RAW,
            ExportTable.WIFI, ExportTable.BLE, ExportTable.GNSS, ExportTable.EVENTS,
        ) + if (options.includePositions) listOf(ExportTable.GNSS_FIXES) else emptyList()
        val totals = paged.associateWith { source.count(it) }
        val rowsTotal = totals.values.sum()
        var rowsDone = 0L
        val counts = LinkedHashMap<ExportTable, Long>()

        val zip = ZipOutputStream(out).apply { setLevel(options.zipLevel) }
        val w = BufferedWriter(OutputStreamWriter(zip, Charsets.UTF_8), 64 * 1024)
        fun entry(name: String) = zip.putNextEntry(ZipEntry("$base/$name"))
        fun endEntry() { w.flush(); zip.closeEntry() }

        entry("sessions.json")
        w.write(ExportJson.sessionsJson(sessions, markers, stats, options.appVersion, options.exportedWallMs, options.zone, options.includePositions))
        endEntry()

        suspend fun pagedFile(t: ExportTable) {
            entry(t.fileName)
            val csv = if (t == ExportTable.CELLS_RAW) null else CsvWriter(w).also { it.header(ExportColumns.header(t)) }
            var last = 0L
            var n = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val rows = source.page(t, last, options.pageSize)
                if (rows.isEmpty()) break
                for (r in rows) {
                    if (csv != null) csv.row(ExportColumns.cells(r, ctx))
                    else {
                        w.write(ExportColumns.rawJsonLine(r as CellSnapshotRow))
                        w.write("\n")
                    }
                }
                last = rows.last().id
                n += rows.size
                rowsDone += rows.size
                onProgress(ExportProgress(t.fileName, rowsDone, rowsTotal))
            }
            counts[t] = n
            endEntry()
        }

        fun smallFile(t: ExportTable, rows: List<ExportRow>) {
            entry(t.fileName)
            val csv = CsvWriter(w)
            csv.header(ExportColumns.header(t))
            rows.forEach { csv.row(ExportColumns.cells(it, ctx)) }
            counts[t] = rows.size.toLong()
            endEntry()
        }

        for (t in listOf(ExportTable.READINGS, ExportTable.CELL_SAMPLES, ExportTable.CELLS, ExportTable.CELLS_RAW,
            ExportTable.WIFI, ExportTable.BLE, ExportTable.GNSS, ExportTable.EVENTS)) pagedFile(t)
        smallFile(ExportTable.MARKERS, markers)
        smallFile(ExportTable.STATS, stats)
        if (options.includePositions) pagedFile(ExportTable.GNSS_FIXES)

        entry("README.txt")
        w.write(ExportReadme.text(options.appVersion, options.exportedWallMs, options.zone, options.includePositions, counts))
        endEntry()
        zip.finish()
        return ExportResult(base, counts)
    }
}
