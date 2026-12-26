package com.rfwalker.app.recording

import com.rfwalker.app.data.BleSeenEntity
import com.rfwalker.app.data.CellSampleEntity
import com.rfwalker.app.data.CellSnapshotEntity
import com.rfwalker.app.data.GnssFixEntity
import com.rfwalker.app.data.GnssSatEntity
import com.rfwalker.app.data.ReadingEntity
import com.rfwalker.app.data.SecondRows
import com.rfwalker.app.data.WifiApEntity
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.CellFreshness
import com.rfwalker.core.survey.CellSample
import com.rfwalker.core.survey.SummaryRow
import com.rfwalker.core.survey.SummaryRows

/**
 * One source batch → the rows the recorder stores. Raw values as given; a missing value gives no row (never a filled-in
 * one). Every row carries the batch's receive time ([ReadingBatch.elapsedNs] / [ReadingBatch.wallMs]) and, where the
 * platform gives it, its own measurement time.
 */
object RowMapping {

    private fun SummaryRow.toEntity(sessionId: Long, elapsedNs: Long, wallMs: Long, source: SourceId) = ReadingEntity(
        sessionId = sessionId, elapsedNs = elapsedNs, measuredElapsedNs = measuredElapsedNs, wallMs = wallMs,
        source = source.name, simSlot = simSlot, rat = metric.rat?.name, targetKey = target.text, metric = metric.code,
        value = value, unit = metric.unit,
    )

    private fun SummaryRow.toEntity(sessionId: Long, b: ReadingBatch<*>, source: SourceId) =
        toEntity(sessionId, b.elapsedNs, b.wallMs, source)

    /** The SIMs the recorder stores: physical slots 0 and 1 only (an eSIM profile is ignored). */
    fun physicalSims(items: List<SimCellReading>): List<SimCellReading> = items.filter { it.slotIndex == 0 || it.slotIndex == 1 }

    /**
     * One second of cellular rows (build 18b: written on the recorder's 1 s tick, not per source emission). Per
     * physical-slot SIM in [sims]:
     * - in service and measured at most [CellFreshness.MAX_AGE_NS] before [elapsedNs]: summary rows and one sample,
     *   both keeping the platform measurement time;
     * - not in service (the platform said so): one sample with rat null;
     * - otherwise (service or cells unknown, or the measurement too old): nothing, so unknown never counts as no
     *   service and an old value is not repeated for ever.
     */
    fun cellularSecond(sessionId: Long, elapsedNs: Long, wallMs: Long, sims: List<SimCellReading>): SecondRows {
        val readings = ArrayList<ReadingEntity>()
        val samples = ArrayList<CellSampleEntity>()
        for (r in physicalSims(sims)) {
            val s = CellSample.of(r, elapsedNs)
            val rat = s.rat
            if (rat == null) {
                if (r.service?.inService == false) samples += CellSampleEntity(
                    sessionId = sessionId, elapsedNs = elapsedNs, wallMs = wallMs, simSlot = r.slotIndex,
                    rat = null, pci = null, channel = null, cellId = null, measuredElapsedNs = null,
                )
                continue
            }
            if (!CellFreshness.isFresh(r, elapsedNs)) continue
            readings += SummaryRows.cellular(r).map { it.toEntity(sessionId, elapsedNs, wallMs, SourceId.CELLULAR) }
            samples += CellSampleEntity(
                sessionId = sessionId, elapsedNs = elapsedNs, wallMs = wallMs, simSlot = r.slotIndex,
                rat = rat.name, pci = s.pci, channel = s.channel, cellId = s.cellId,
                measuredElapsedNs = CellFreshness.measuredNs(r),
            )
        }
        return SecondRows(readings = readings, cellSamples = samples)
    }

    /** Every cell of [sims] as a snapshot, at the batch's receive time (the recorder passes only SIMs whose cells changed). */
    fun cellSnapshots(sessionId: Long, b: ReadingBatch<*>, sims: List<SimCellReading>): List<CellSnapshotEntity> =
        physicalSims(sims).flatMap { r ->
            r.cells.map { c ->
                CellSnapshotEntity(
                    sessionId = sessionId, elapsedNs = b.elapsedNs, measuredElapsedNs = c.measuredElapsedNs,
                    wallMs = b.wallMs, simSlot = r.slotIndex, registered = c.isRegistered, rat = c.identity.rat.name,
                    mcc = c.identity.mcc, mnc = c.identity.mnc, area = c.identity.areaCode, cellId = c.identity.cellId,
                    pci = c.identity.pci, channel = c.identity.channel, bandwidthKhz = c.identity.bandwidthKhz,
                    rawJson = JsonText.obj("raw" to c.rawDump, "connectionStatus" to c.connectionStatus),
                )
            }
        }

    fun wifi(sessionId: Long, b: ReadingBatch<WifiReading>, watchedSsids: Set<String>): SecondRows = SecondRows(
        readings = SummaryRows.wifi(b.items, watchedSsids).map { it.toEntity(sessionId, b, SourceId.WIFI) },
        wifiAps = b.items.filterIsInstance<WifiApReading>().map { ap ->
            WifiApEntity(
                sessionId = sessionId, elapsedNs = b.elapsedNs, measuredElapsedNs = ap.scanTimestampUs?.times(1_000L),
                wallMs = b.wallMs, bssid = ap.bssid, ssid = ap.ssid, freqMhz = ap.freqMhz.value.toInt(),
                center0Mhz = ap.centerFreq0Mhz, center1Mhz = ap.centerFreq1Mhz, channelWidthCode = ap.channelWidthCode,
                standardCode = ap.standardCode, capabilities = ap.capabilities, rssiDbm = ap.rssiDbm.value,
            )
        },
    )

    /**
     * One row per address: the newest advert that has an RSSI (its value and timestamp) and how many adverts of the
     * address the batch held. An address whose adverts all lacked an RSSI (127 = not available) gets no row: the
     * column holds measured values only and is not nullable.
     */
    fun ble(sessionId: Long, b: ReadingBatch<BtReading>, targets: Set<String>): SecondRows = SecondRows(
        readings = SummaryRows.ble(b.items, targets).map { it.toEntity(sessionId, b, SourceId.BLE) },
        bleSeen = b.items.filterIsInstance<BleAdvReading>().groupBy { it.address }.mapNotNull { (address, adverts) ->
            val latest = adverts.filter { it.rssiDbm != null }.maxByOrNull { it.timestampNs } ?: return@mapNotNull null
            BleSeenEntity(
                sessionId = sessionId, elapsedNs = b.elapsedNs, measuredElapsedNs = latest.timestampNs, wallMs = b.wallMs,
                address = address, name = latest.name, rssiDbm = latest.rssiDbm!!.value, txPowerDbm = latest.txPowerDbm,
                companyId = latest.manufacturerData.firstOrNull()?.companyId, advertsInSecond = adverts.size,
            )
        },
    )

    /** Satellites always; the position only when Settings > Store GNSS position is on. */
    fun gnss(sessionId: Long, b: ReadingBatch<GnssReading>, storePosition: Boolean): SecondRows = SecondRows(
        readings = SummaryRows.gnss(b.items, b.elapsedNs).map { it.toEntity(sessionId, b, SourceId.GNSS) },
        gnssSats = b.items.filterIsInstance<GnssSatReading>().map { s ->
            GnssSatEntity(
                sessionId = sessionId, elapsedNs = b.elapsedNs, wallMs = b.wallMs, constellationCode = s.constellationCode,
                svid = s.svid, cn0DbHz = s.cn0DbHz?.value, usedInFix = s.usedInFix, elevationDeg = s.elevationDeg,
                azimuthDeg = s.azimuthDeg, carrierHz = s.carrierFreqHz,
            )
        },
        gnssFixes = if (!storePosition) emptyList() else b.items.filterIsInstance<GnssFixReading>().map { f ->
            GnssFixEntity(
                sessionId = sessionId, elapsedNs = b.elapsedNs, wallMs = b.wallMs, fixElapsedNs = f.fixElapsedNs,
                latitudeDeg = f.latitudeDeg, longitudeDeg = f.longitudeDeg, accuracyM = f.horizontalAccuracyM,
            )
        },
    )
}
