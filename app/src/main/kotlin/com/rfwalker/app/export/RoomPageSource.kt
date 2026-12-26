package com.rfwalker.app.export

import com.rfwalker.app.data.BleSeenEntity
import com.rfwalker.app.data.CellSampleEntity
import com.rfwalker.app.data.CellSnapshotEntity
import com.rfwalker.app.data.EventEntity
import com.rfwalker.app.data.ExportDao
import com.rfwalker.app.data.GnssFixEntity
import com.rfwalker.app.data.GnssSatEntity
import com.rfwalker.app.data.ReadingEntity
import com.rfwalker.app.data.WifiApEntity
import com.rfwalker.core.export.BleSeenRow
import com.rfwalker.core.export.CellSampleRow
import com.rfwalker.core.export.CellSnapshotRow
import com.rfwalker.core.export.EventRow
import com.rfwalker.core.export.ExportRow
import com.rfwalker.core.export.ExportSession
import com.rfwalker.core.export.ExportTable
import com.rfwalker.core.export.GnssFixRow
import com.rfwalker.core.export.GnssSatRow
import com.rfwalker.core.export.MarkerRow
import com.rfwalker.core.export.PageSource
import com.rfwalker.core.export.ReadingRow
import com.rfwalker.core.export.StatRow
import com.rfwalker.core.export.WifiApRow

/** Reads the selected sessions' rows from Room in keyset pages, so a 2-hour LOG never sits in memory at once. */
class RoomPageSource(private val dao: ExportDao, private val ids: List<Long>) : PageSource {
    override suspend fun sessions(): List<ExportSession> = dao.sessions(ids).map {
        ExportSession(
            it.id, it.name, it.notes, it.kind, it.startWallMs, it.startElapsedNs, it.endWallMs, it.endElapsedNs,
            it.plannedLengthS, it.lowPower, it.enabledSources, it.deviceModel, it.androidVersion, it.sim1Operator,
            it.sim2Operator, it.settingsSnapshotJson, it.endReason,
        )
    }

    override suspend fun markers(): List<MarkerRow> =
        dao.markers(ids).map { MarkerRow(it.id, it.sessionId, it.number, it.elapsedNs, it.wallMs, it.note) }

    override suspend fun stats(): List<StatRow> = dao.stats(ids).map {
        StatRow(it.id, it.sessionId, it.targetKey, it.metric, it.unit, it.n, it.median, it.mean, it.min, it.max,
            it.p10, it.p90, it.stdev, it.extraJson)
    }

    override suspend fun count(t: ExportTable): Long = when (t) {
        ExportTable.READINGS -> dao.countReading(ids)
        ExportTable.CELL_SAMPLES -> dao.countCellSample(ids)
        ExportTable.CELLS, ExportTable.CELLS_RAW -> dao.countCellSnapshot(ids)
        ExportTable.WIFI -> dao.countWifiAp(ids)
        ExportTable.BLE -> dao.countBleSeen(ids)
        ExportTable.GNSS -> dao.countGnssSat(ids)
        ExportTable.GNSS_FIXES -> dao.countGnssFix(ids)
        ExportTable.EVENTS -> dao.countEvent(ids)
        ExportTable.MARKERS -> dao.markers(ids).size.toLong()
        ExportTable.STATS -> dao.stats(ids).size.toLong()
    }

    override suspend fun page(t: ExportTable, afterId: Long, limit: Int): List<ExportRow> = when (t) {
        ExportTable.READINGS -> dao.pageReading(ids, afterId, limit).map(::reading)
        ExportTable.CELL_SAMPLES -> dao.pageCellSample(ids, afterId, limit).map(::cellSample)
        ExportTable.CELLS, ExportTable.CELLS_RAW -> dao.pageCellSnapshot(ids, afterId, limit).map(::snapshot)
        ExportTable.WIFI -> dao.pageWifiAp(ids, afterId, limit).map(::wifi)
        ExportTable.BLE -> dao.pageBleSeen(ids, afterId, limit).map(::ble)
        ExportTable.GNSS -> dao.pageGnssSat(ids, afterId, limit).map(::sat)
        ExportTable.GNSS_FIXES -> dao.pageGnssFix(ids, afterId, limit).map(::fix)
        ExportTable.EVENTS -> dao.pageEvent(ids, afterId, limit).map(::event)
        ExportTable.MARKERS, ExportTable.STATS -> emptyList()
    }

    private fun reading(e: ReadingEntity) = ReadingRow(e.id, e.sessionId, e.elapsedNs, e.measuredElapsedNs, e.wallMs,
        e.source, e.simSlot, e.rat, e.targetKey, e.metric, e.value, e.unit)

    private fun cellSample(e: CellSampleEntity) = CellSampleRow(e.id, e.sessionId, e.elapsedNs, e.wallMs, e.simSlot,
        e.rat, e.pci, e.channel, e.cellId, e.measuredElapsedNs)

    private fun snapshot(e: CellSnapshotEntity) = CellSnapshotRow(e.id, e.sessionId, e.elapsedNs, e.measuredElapsedNs,
        e.wallMs, e.simSlot, e.registered, e.rat, e.mcc, e.mnc, e.area, e.cellId, e.pci, e.channel, e.bandwidthKhz, e.rawJson)

    private fun wifi(e: WifiApEntity) = WifiApRow(e.id, e.sessionId, e.elapsedNs, e.measuredElapsedNs, e.wallMs, e.bssid,
        e.ssid, e.freqMhz, e.center0Mhz, e.center1Mhz, e.channelWidthCode, e.standardCode, e.capabilities, e.rssiDbm)

    private fun ble(e: BleSeenEntity) = BleSeenRow(e.id, e.sessionId, e.elapsedNs, e.measuredElapsedNs, e.wallMs, e.address,
        e.name, e.rssiDbm, e.txPowerDbm, e.companyId, e.advertsInSecond)

    private fun sat(e: GnssSatEntity) = GnssSatRow(e.id, e.sessionId, e.elapsedNs, e.wallMs, e.constellationCode, e.svid,
        e.cn0DbHz, e.usedInFix, e.elevationDeg, e.azimuthDeg, e.carrierHz)

    private fun fix(e: GnssFixEntity) = GnssFixRow(e.id, e.sessionId, e.elapsedNs, e.wallMs, e.fixElapsedNs, e.latitudeDeg,
        e.longitudeDeg, e.accuracyM)

    private fun event(e: EventEntity) = EventRow(e.id, e.sessionId, e.elapsedNs, e.wallMs, e.type, e.detailJson)
}
