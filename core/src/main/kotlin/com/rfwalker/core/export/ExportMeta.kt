package com.rfwalker.core.export

import com.rfwalker.core.format.JsonText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ExportNames {
    private val stampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT)

    /** `rfwalker_<part>_<yyyyMMdd-HHmm>`: the part is the one session's name made file-safe, or `sessions`. */
    fun baseName(sessions: List<ExportSession>, exportWallMs: Long, zone: ZoneId): String {
        val part = if (sessions.size == 1) safe(sessions[0].name) else "sessions"
        val stamp = stampFormat.format(Instant.ofEpochMilli(exportWallMs).atZone(zone))
        return "rfwalker_${part}_$stamp"
    }

    private fun safe(name: String): String {
        val cleaned = name.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '_' || it == '-') it else '-' }
            .joinToString("").replace(Regex("-+"), "-").trim('-').take(40).trim('-')
        return cleaned.ifEmpty { "session" }
    }
}

object ExportJson {
    fun sessionsJson(
        sessions: List<ExportSession>,
        markers: List<MarkerRow>,
        stats: List<StatRow>,
        appVersion: String,
        exportedWallMs: Long,
        zone: ZoneId,
        positionsIncluded: Boolean,
    ): String {
        fun parsed(text: String?): Any? = text?.let { JsonText.parseObject(it) ?: it }
        val list = sessions.map { s ->
            linkedMapOf<String, Any?>(
                "id" to s.id,
                "name" to s.name,
                "notes" to s.notes,
                "kind" to s.kind,
                "start_wall_ms" to s.startWallMs,
                "start_wall_iso" to Csv.iso(s.startWallMs, zone),
                "start_elapsed_ns" to s.startElapsedNs,
                "end_wall_ms" to s.endWallMs,
                "end_wall_iso" to s.endWallMs?.let { Csv.iso(it, zone) },
                "end_elapsed_ns" to s.endElapsedNs,
                "planned_length_s" to s.plannedLengthS,
                "low_power" to s.lowPower,
                "enabled_sources" to s.enabledSources,
                "device_model" to s.deviceModel,
                "android_version" to s.androidVersion,
                "sim1_operator" to s.sim1Operator,
                "sim2_operator" to s.sim2Operator,
                "end_reason" to s.endReason,
                "settings" to parsed(s.settingsSnapshotJson),
                "markers" to markers.filter { it.sessionId == s.id }.map { m ->
                    linkedMapOf<String, Any?>(
                        "number" to m.number, "elapsed_ns" to m.elapsedNs, "wall_ms" to m.wallMs,
                        "wall_iso" to Csv.iso(m.wallMs, zone), "note" to m.note,
                    )
                },
                "stats" to stats.filter { it.sessionId == s.id }.map { r ->
                    linkedMapOf<String, Any?>(
                        "target_key" to r.targetKey, "metric" to r.metric, "unit" to r.unit, "n" to r.n,
                        "median" to r.median, "mean" to r.mean, "min" to r.min, "max" to r.max, "p10" to r.p10,
                        "p90" to r.p90, "stdev" to r.stdev, "extra" to parsed(r.extraJson),
                    )
                },
            )
        }
        return JsonText.value(
            linkedMapOf<String, Any?>(
                "app_version" to appVersion,
                "exported_at" to Csv.iso(exportedWallMs, zone),
                "positions_included" to positionsIncluded,
                "sessions" to list,
            ),
        )
    }
}

object ExportReadme {
    private val common = mapOf(
        "session_id" to "id of the session (see sessions.json)",
        "session_name" to "name of the session",
        "wall_iso" to "wall-clock time of the row with the phone's UTC offset, millisecond precision",
        "t_rel_s" to "seconds since the session started (elapsed_ns minus the session's start), 3 decimals",
        "elapsed_ns" to "raw phone elapsed-realtime clock in ns when the row was recorded",
        "measured_elapsed_ns" to "raw elapsed-realtime ns of the platform measurement behind the value (empty when unknown)",
        "measured_t_rel_s" to "seconds since the session started at measured_elapsed_ns",
    )

    private val docs: Map<String, String> = common + mapOf(
        "source" to "radio source: cellular, wifi, ble or gnss",
        "sim_slot" to "physical SIM slot index (0 or 1)",
        "rat" to "radio access technology as stored: GSM, UMTS, LTE or NR (empty = no service)",
        "key" to "target key the value belongs to (a cell, an access point, a device, a satellite)",
        "metric" to "metric name",
        "value" to "raw value in the unit of the unit column",
        "unit" to "unit of the value or statistic",
        "pci" to "physical cell id (LTE, NR) or scrambling code (UMTS)",
        "channel" to "raw channel number: ARFCN, UARFCN, EARFCN or NR-ARFCN",
        "cell_id" to "raw cell identity (CID, CI or NCI)",
        "registered" to "true when the cell is a registered (serving) cell",
        "mcc" to "mobile country code",
        "mnc" to "mobile network code",
        "area" to "location or tracking area code (LAC or TAC)",
        "bandwidth_khz" to "bandwidth in kHz as reported by the platform (often empty)",
        "bssid" to "access point MAC address",
        "ssid" to "network name as stored; control characters written as \\xNN",
        "ssid_hex" to "UTF-8 bytes of the stored name in hex",
        "freq_mhz" to "centre frequency of the channel the AP was seen on, MHz",
        "center0_mhz" to "raw centre frequency 0 from the scan result, MHz (0 = none)",
        "center1_mhz" to "raw centre frequency 1 from the scan result, MHz (0 = none)",
        "channel_width_code" to "raw ScanResult channel width code (0 = 20 MHz ... 4 = 80+80 MHz, 5 = 320 MHz)",
        "standard_code" to "raw ScanResult Wi-Fi standard code",
        "capabilities" to "raw ScanResult capabilities string",
        "rssi_dbm" to "received signal strength in dBm",
        "address" to "Bluetooth device address (random addresses rotate)",
        "name" to "advertised device name (empty if none)",
        "tx_power_dbm" to "advertised transmit power in dBm (empty if none)",
        "company_id" to "Bluetooth SIG company id from the manufacturer data",
        "adverts_in_second" to "adverts received from the device in that second",
        "constellation_code" to "raw GnssStatus constellation code",
        "svid" to "satellite id within its constellation",
        "cn0_dbhz" to "carrier-to-noise density in dB-Hz",
        "used_in_fix" to "true when the satellite was used in the position fix",
        "elevation_deg" to "satellite elevation in degrees",
        "azimuth_deg" to "satellite azimuth in degrees",
        "carrier_hz" to "carrier frequency in Hz (empty when unknown)",
        "fix_elapsed_ns" to "elapsed-realtime ns of the position fix",
        "latitude_deg" to "latitude in degrees",
        "longitude_deg" to "longitude in degrees",
        "accuracy_m" to "horizontal accuracy in metres",
        "type" to "event type",
        "detail_json" to "event details as JSON",
        "number" to "marker number within the session",
        "note" to "marker note",
        "target_key" to "target the statistic is for",
        "n" to "number of values",
        "median" to "median", "mean" to "mean", "min" to "minimum", "max" to "maximum",
        "p10" to "10th percentile", "p90" to "90th percentile", "stdev" to "sample standard deviation (n - 1)",
        "extra_json" to "extra statistics as JSON",
        "band_derived" to "band computed from the raw channel or frequency",
        "dl_freq_mhz_derived" to "downlink frequency in MHz computed from the raw channel",
        "bandwidth_mhz_derived" to "bandwidth_khz divided by 1000",
        "channel_derived" to "Wi-Fi channel number computed from freq_mhz",
        "width_mhz_derived" to "channel width in MHz computed from channel_width_code",
        "standard_derived" to "Wi-Fi standard name computed from standard_code",
        "security_derived" to "security type parsed from capabilities",
        "vendor_derived" to "vendor from the IEEE list by BSSID, or randomized",
        "ssid_hidden_derived" to "true when the name is empty or all zero bytes",
        "company_derived" to "company name for company_id from the Bluetooth SIG list",
        "constellation_derived" to "constellation name computed from constellation_code",
        "signal_derived" to "signal name (L1, E5a, B1I ...) computed from the constellation and carrier_hz",
    )

    fun text(
        appVersion: String,
        exportedWallMs: Long,
        zone: ZoneId,
        positionsIncluded: Boolean,
        rowCounts: Map<ExportTable, Long>,
    ): String {
        val nl = "\r\n"
        val sb = StringBuilder()
        sb.append("RF Walker export").append(nl)
        sb.append("App version ").append(appVersion).append(", exported ").append(Csv.iso(exportedWallMs, zone)).append(nl).append(nl)
        sb.append("This ZIP holds the recorded sessions you selected: raw readings exactly as stored, plus columns ")
            .append("computed from them. Columns ending in _derived are computed by the app from the raw columns, ")
            .append("never measured. An empty cell means the value is not available.").append(nl).append(nl)
        sb.append("Files").append(nl)
        sb.append("sessions.json: sessions, settings, markers and statistics").append(nl)
        ExportTable.entries.filter { it != ExportTable.GNSS_FIXES }.forEach { t ->
            sb.append(t.fileName).append(": ").append(rowCounts[t] ?: 0L).append(" rows").append(nl)
        }
        if (positionsIncluded) {
            sb.append("gnss_fixes.csv: ").append(rowCounts[ExportTable.GNSS_FIXES] ?: 0L).append(" rows").append(nl)
        } else {
            sb.append("GNSS positions: not included (switch off or not stored)").append(nl)
        }
        sb.append("cells_raw.jsonl: one JSON object per line, the platform's raw cell text in the raw field").append(nl)
        sb.append(nl).append("Time").append(nl)
        sb.append("wall_iso is the phone's wall clock with its UTC offset. elapsed_ns is the raw elapsed-realtime clock; ")
            .append("t_rel_s is seconds since the session started. measured_* is when the platform produced the ")
            .append("measurement, which can be older than the row (a value repeats at most 10 s).").append(nl).append(nl)
        sb.append("Statistics").append(nl)
        sb.append("Statistics are computed in the dB domain: mean, median, percentiles and standard deviation use the ")
            .append("dB values directly, not linear power. Percentiles use linear interpolation between closest ranks; ")
            .append("stdev is the sample (n - 1) one. A target with fewer than 3 values is insufficient data.")
            .append(nl).append(nl)
        sb.append("Format").append(nl)
        sb.append("CSV files are UTF-8 with a byte-order mark, comma separated, CRLF line ends, decimal point. ")
            .append("Excel keeps only 15 significant digits, so very long numbers (elapsed_ns, cell_id, ")
            .append("measured_elapsed_ns) can lose their last digits there; pandas and LibreOffice keep them ")
            .append("when the column is read as text or integer.").append(nl).append(nl)
        sb.append("Columns").append(nl)
        ExportTable.entries.filter { it != ExportTable.CELLS_RAW }.forEach { t ->
            sb.append(nl).append(t.fileName)
            if (t == ExportTable.GNSS_FIXES && !positionsIncluded) sb.append(" (only when GNSS positions are included)")
            sb.append(nl)
            ExportColumns.header(t).forEach { col ->
                sb.append("  ").append(col).append(": ").append(docs[col] ?: "").append(nl)
            }
        }
        return sb.toString()
    }
}
