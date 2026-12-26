package com.rfwalker.core.export

import com.rfwalker.core.ble.CompanyIds
import com.rfwalker.core.cellular.ChannelLabels
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.gnss.GnssBand
import com.rfwalker.core.gnss.GnssBands
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.Rat
import com.rfwalker.core.wifi.MacVendor
import com.rfwalker.core.wifi.WifiChannels
import com.rfwalker.core.wifi.WifiSecurity
import com.rfwalker.core.wifi.WifiSecurityParser
import com.rfwalker.core.wifi.isHiddenSsid
import com.rfwalker.core.wifi.wifiStandardLabel

/**
 * Column names and cell values of every export file. Raw columns are the stored values; every column ending in
 * `_derived` is computed here from existing `:core` helpers and is an empty cell when unknown (never "—").
 */
object ExportColumns {
    private val COMMON = listOf("session_id", "session_name", "wall_iso", "t_rel_s", "elapsed_ns")
    private val MEASURED = listOf("measured_elapsed_ns", "measured_t_rel_s")

    fun header(t: ExportTable): List<String> = when (t) {
        ExportTable.READINGS ->
            COMMON + MEASURED + listOf("source", "sim_slot", "rat", "key", "metric", "value", "unit")
        ExportTable.CELL_SAMPLES ->
            COMMON + MEASURED + listOf("sim_slot", "rat", "pci", "channel", "cell_id", "band_derived", "dl_freq_mhz_derived")
        ExportTable.CELLS ->
            COMMON + MEASURED + listOf(
                "sim_slot", "registered", "rat", "mcc", "mnc", "area", "cell_id", "pci", "channel", "bandwidth_khz",
                "band_derived", "dl_freq_mhz_derived", "bandwidth_mhz_derived",
            )
        ExportTable.CELLS_RAW -> throw IllegalArgumentException("cells_raw.jsonl has no header")
        ExportTable.WIFI ->
            COMMON + MEASURED + listOf(
                "bssid", "ssid", "ssid_hex", "freq_mhz", "center0_mhz", "center1_mhz", "channel_width_code", "standard_code",
                "capabilities", "rssi_dbm", "band_derived", "channel_derived", "width_mhz_derived",
                "standard_derived", "security_derived", "vendor_derived", "ssid_hidden_derived",
            )
        ExportTable.BLE ->
            COMMON + MEASURED + listOf(
                "address", "name", "rssi_dbm", "tx_power_dbm", "company_id", "adverts_in_second", "company_derived",
            )
        ExportTable.GNSS ->
            COMMON + listOf(
                "constellation_code", "svid", "cn0_dbhz", "used_in_fix", "elevation_deg", "azimuth_deg", "carrier_hz",
                "constellation_derived", "band_derived", "signal_derived",
            )
        ExportTable.GNSS_FIXES -> COMMON + listOf("fix_elapsed_ns", "latitude_deg", "longitude_deg", "accuracy_m")
        ExportTable.EVENTS -> COMMON + listOf("type", "detail_json")
        ExportTable.MARKERS -> COMMON + listOf("number", "note")
        ExportTable.STATS -> listOf(
            "session_id", "session_name", "target_key", "metric", "unit", "n", "median", "mean", "min", "max",
            "p10", "p90", "stdev", "extra_json",
        )
    }

    fun cells(row: ExportRow, ctx: ExportContext): List<Any?> {
        val s = ctx.sessions[row.sessionId]
        val name = s?.name ?: ""
        fun rel(ns: Long?): Csv.Fixed? =
            if (ns == null || s == null) null else Csv.Fixed(Csv.fixed((ns - s.startElapsedNs) / 1e9, 3))
        fun common(elapsedNs: Long, wallMs: Long) =
            listOf(row.sessionId, name, Csv.iso(wallMs, ctx.zone), rel(elapsedNs), elapsedNs)
        fun measured(ns: Long?) = listOf(ns, rel(ns))

        return when (row) {
            is ReadingRow -> common(row.elapsedNs, row.wallMs) + measured(row.measuredElapsedNs) +
                listOf(row.source, row.simSlot, row.rat, row.targetKey, row.metric, row.value, row.unit)
            is CellSampleRow -> {
                val d = cellDerived(row.rat, null, null, null, row.cellId, row.pci, row.channel)
                common(row.elapsedNs, row.wallMs) + measured(row.measuredElapsedNs) +
                    listOf(row.simSlot, row.rat, row.pci, row.channel, row.cellId, d.first, d.second)
            }
            is CellSnapshotRow -> {
                val d = cellDerived(row.rat, row.mcc, row.mnc, row.area, row.cellId, row.pci, row.channel)
                common(row.elapsedNs, row.wallMs) + measured(row.measuredElapsedNs) + listOf(
                    row.simSlot, row.registered, row.rat, row.mcc, row.mnc, row.area, row.cellId, row.pci,
                    row.channel, row.bandwidthKhz, d.first, d.second, row.bandwidthKhz?.let { it / 1000.0 },
                )
            }
            is WifiApRow -> {
                val vendor = when (val v = ctx.oui.lookup(row.bssid)) {
                    is MacVendor.Known -> v.name
                    MacVendor.Randomized -> "randomized"
                    else -> null
                }
                val security = if (row.capabilities.isBlank()) null
                else WifiSecurityParser.parse(row.capabilities).takeIf { it != WifiSecurity.UNKNOWN }?.label
                common(row.elapsedNs, row.wallMs) + measured(row.measuredElapsedNs) + listOf(
                    row.bssid, SsidText.escaped(row.ssid), SsidText.hex(row.ssid), row.freqMhz, row.center0Mhz,
                    row.center1Mhz, row.channelWidthCode, row.standardCode, row.capabilities, row.rssiDbm,
                    WifiChannels.bandOf(row.freqMhz)?.label,
                    WifiChannels.channelOf(row.freqMhz),
                    WifiChannels.widthMhz(row.channelWidthCode),
                    wifiStandardLabel(row.standardCode).takeIf { it != "—" },
                    security, vendor, isHiddenSsid(row.ssid),
                )
            }
            is BleSeenRow -> common(row.elapsedNs, row.wallMs) + measured(row.measuredElapsedNs) + listOf(
                row.address, row.name, row.rssiDbm, row.txPowerDbm, row.companyId, row.advertsInSecond,
                row.companyId?.let { CompanyIds.name(it) },
            )
            is GnssSatRow -> {
                val c = Constellation.fromCode(row.constellationCode)
                common(row.elapsedNs, row.wallMs) + listOf(
                    row.constellationCode, row.svid, row.cn0DbHz, row.usedInFix, row.elevationDeg, row.azimuthDeg,
                    row.carrierHz,
                    c.label.takeIf { c != Constellation.UNKNOWN },
                    GnssBands.of(row.carrierHz).takeIf { it != GnssBand.UNKNOWN }?.label,
                    GnssBands.signalName(c, row.carrierHz),
                )
            }
            is GnssFixRow -> common(row.elapsedNs, row.wallMs) +
                listOf(row.fixElapsedNs, row.latitudeDeg, row.longitudeDeg, row.accuracyM)
            is EventRow -> common(row.elapsedNs, row.wallMs) + listOf(row.type, row.detailJson)
            is MarkerRow -> common(row.elapsedNs, row.wallMs) + listOf(row.number, row.note)
            is StatRow -> listOf(
                row.sessionId, name, row.targetKey, row.metric, row.unit, row.n, row.median, row.mean, row.min,
                row.max, row.p10, row.p90, row.stdev, row.extraJson,
            )
        }
    }

    /** One line of `cells_raw.jsonl`: the stored platform text is inserted verbatim when it is a JSON object. */
    fun rawJsonLine(row: CellSnapshotRow): String {
        val trimmed = row.rawJson.trim()
        val raw = if (trimmed.startsWith("{") && '\n' !in trimmed && '\r' !in trimmed) trimmed else JsonText.value(row.rawJson)
        return "{\"session_id\":${row.sessionId},\"elapsed_ns\":${row.elapsedNs},\"sim_slot\":${row.simSlot},\"raw\":$raw}"
    }

    private fun cellDerived(
        rat: String?, mcc: String?, mnc: String?, area: Int?, cellId: Long?, pci: Int?, channel: Int?,
    ): Pair<String?, Double?> {
        val r = rat?.let { runCatching { Rat.valueOf(it) }.getOrNull() } ?: return null to null
        val sum = ChannelLabels.summarize(CellIdentity(r, mcc, mnc, area, cellId, pci, channel))
        return sum.bandLabel to sum.dlMhz?.value
    }
}
