package com.rfwalker.core.export

import com.rfwalker.core.wifi.OuiTable
import java.time.ZoneId

/** One session as the export sees it: the stored fields of the `session` table, nothing computed. */
data class ExportSession(
    val id: Long,
    val name: String,
    val notes: String,
    val kind: String,
    val startWallMs: Long,
    val startElapsedNs: Long,
    val endWallMs: Long?,
    val endElapsedNs: Long?,
    val plannedLengthS: Int?,
    val lowPower: Boolean,
    val enabledSources: String,
    val deviceModel: String,
    val androidVersion: String,
    val sim1Operator: String?,
    val sim2Operator: String?,
    val settingsSnapshotJson: String,
    val endReason: String?,
)

/** A stored row of one table, field for field like the Room entity of the same name. */
sealed interface ExportRow {
    val id: Long
    val sessionId: Long
}

data class ReadingRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val measuredElapsedNs: Long?,
    val wallMs: Long, val source: String, val simSlot: Int?, val rat: String?, val targetKey: String,
    val metric: String, val value: Double, val unit: String,
) : ExportRow

data class CellSampleRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val wallMs: Long, val simSlot: Int,
    val rat: String?, val pci: Int?, val channel: Int?, val cellId: Long?, val measuredElapsedNs: Long?,
) : ExportRow

data class CellSnapshotRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val measuredElapsedNs: Long?,
    val wallMs: Long, val simSlot: Int, val registered: Boolean, val rat: String, val mcc: String?, val mnc: String?,
    val area: Int?, val cellId: Long?, val pci: Int?, val channel: Int?, val bandwidthKhz: Int?, val rawJson: String,
) : ExportRow

data class WifiApRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val measuredElapsedNs: Long?,
    val wallMs: Long, val bssid: String, val ssid: String?, val freqMhz: Int, val center0Mhz: Int, val center1Mhz: Int,
    val channelWidthCode: Int, val standardCode: Int, val capabilities: String, val rssiDbm: Int,
) : ExportRow

data class BleSeenRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val measuredElapsedNs: Long?,
    val wallMs: Long, val address: String, val name: String?, val rssiDbm: Int, val txPowerDbm: Int?,
    val companyId: Int?, val advertsInSecond: Int,
) : ExportRow

data class GnssSatRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val wallMs: Long,
    val constellationCode: Int, val svid: Int, val cn0DbHz: Double?, val usedInFix: Boolean,
    val elevationDeg: Float?, val azimuthDeg: Float?, val carrierHz: Double?,
) : ExportRow

data class GnssFixRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val wallMs: Long,
    val fixElapsedNs: Long, val latitudeDeg: Double, val longitudeDeg: Double, val accuracyM: Float?,
) : ExportRow

data class EventRow(
    override val id: Long, override val sessionId: Long, val elapsedNs: Long, val wallMs: Long,
    val type: String, val detailJson: String,
) : ExportRow

data class MarkerRow(
    override val id: Long, override val sessionId: Long, val number: Int, val elapsedNs: Long, val wallMs: Long,
    val note: String?,
) : ExportRow

data class StatRow(
    override val id: Long, override val sessionId: Long, val targetKey: String, val metric: String, val unit: String,
    val n: Int, val median: Double?, val mean: Double?, val min: Double?, val max: Double?, val p10: Double?,
    val p90: Double?, val stdev: Double?, val extraJson: String?,
) : ExportRow

enum class ExportTable(val fileName: String) {
    READINGS("readings.csv"),
    CELL_SAMPLES("cell_samples.csv"),
    CELLS("cells.csv"),
    CELLS_RAW("cells_raw.jsonl"),
    WIFI("wifi.csv"),
    BLE("ble.csv"),
    GNSS("gnss.csv"),
    EVENTS("events.csv"),
    MARKERS("markers.csv"),
    STATS("stats.csv"),
    GNSS_FIXES("gnss_fixes.csv"),
}

class ExportContext(val sessions: Map<Long, ExportSession>, val zone: ZoneId, val oui: OuiTable)
