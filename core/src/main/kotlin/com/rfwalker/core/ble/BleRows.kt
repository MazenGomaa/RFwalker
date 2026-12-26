package com.rfwalker.core.ble

import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BleScanInfo
import java.util.Locale

/** Label/value rows for a device's details and the raw dump. Missing values are "—". */
object BleRows {
    private fun opt(v: Any?) = v?.toString() ?: MISSING
    /** A name exactly as sent, in quotes, so a blank or space-padded name is visible. */
    fun quoted(name: String?) = name?.let { "\"$it\"" } ?: MISSING
    private fun yn(v: Boolean?) = when (v) { null -> MISSING; true -> "yes"; false -> "no" }

    /** Platform fields of one advert (what `ScanResult` / `ScanRecord` returned), with derived labels next to codes. */
    fun advertRows(a: BleAdvReading): List<Pair<String, String>> = listOf(
        "Address type" to (a.addressType?.let { "${BleAddressKind.of(it, a.address).label} (code $it)" } ?: MISSING),
        "Advertised name" to quoted(a.name),
        "Cached name" to quoted(a.cachedName),
        "Device type" to (AdParser.deviceTypeLabel(a.deviceType) ?: MISSING),
        "Connectable" to yn(a.connectable),
        "Advert kind" to when (a.legacy) { null -> MISSING; true -> "legacy"; false -> "extended" },
        "Primary PHY" to (AdParser.phyLabel(a.primaryPhy) ?: MISSING),
        "Secondary PHY" to (AdParser.phyLabel(a.secondaryPhy) ?: MISSING),
        "Advertising SID" to (a.advertisingSid?.let { if (it == 255) "none" else it.toString() } ?: MISSING),
        "Periodic interval" to (a.periodicIntervalUnits?.let { if (it == 0) "none" else String.format(Locale.ROOT, "%.2f ms", it * 1.25) } ?: MISSING),
        "Data status" to (a.dataStatus?.let { when (it) { 0 -> "complete"; 1 -> "truncated"; else -> "code $it" } } ?: MISSING),
        "TX power (extended header)" to (a.txPowerDbm?.let { "$it dBm" } ?: MISSING),
        "TX power (AD field)" to (a.advTxPowerDbm?.let { "$it dBm" } ?: MISSING),
        "Flags" to (a.advertiseFlags?.let { "${AdParser.flagsLabel(it)} (0x%02X)".format(it) } ?: MISSING),
        "Service UUIDs" to a.serviceUuids.joinToString(" · ") { AdParser.uuidLabel(it) }.ifEmpty { MISSING },
        "Solicited UUIDs" to a.solicitationUuids.joinToString(" · ") { AdParser.uuidLabel(it) }.ifEmpty { MISSING },
    ) + a.manufacturerData.map { "Manufacturer ${CompanyIds.label(it.companyId)}" to AdParser.hex(it.bytes).ifEmpty { "(empty)" } } +
        a.serviceData.map { "Service data ${AdParser.uuidLabel(it.uuid)}" to AdParser.hex(it.bytes).ifEmpty { "(empty)" } }

    /** Every AD structure of the raw bytes: name, type code and data in hex. */
    fun structureRows(a: BleAdvReading): List<Pair<String, String>> {
        val p = AdParser.parse(a.rawBytes)
        val rows = p.structures.map { s ->
            val decoded = when (s.type) {
                0x19 -> if (s.data.size >= 2) " = " + AdParser.appearanceLabel(AdParser.u16le(s.data, 0)) else ""
                0x01 -> if (s.data.isNotEmpty()) " = " + AdParser.flagsLabel(s.data[0].toInt() and 0xFF) else ""
                0x08, 0x09, 0x30 -> " = \"" + String(s.data, Charsets.UTF_8) + "\""
                else -> ""
            }
            "${AdParser.adTypeName(s.type)} (0x%02X)".format(s.type) to (AdParser.hex(s.data).ifEmpty { "(empty)" } + decoded)
        }
        return if (p.malformed) rows + ("Malformed" to "a length ran past the end of the data") else rows
    }

    fun scanInfoLine(s: BleScanInfo?): String = if (s == null) "Scan: -" else
        "Scan: scanning=${s.scanning} lingering=${s.lingering} startsLast30s=${s.startsInWindow}/5 totalStarts=${s.totalStarts}" +
            " startedNs=${s.scanStartedNs ?: "-"} lastFailure=${s.lastFailureCode?.let { "$it ${scanFailureLabel(it)}" } ?: "-"}" +
            " extended=${s.extendedScan ?: "-"} advertsInBatch=${s.advertsInBatch}"

    /** `ScanCallback.SCAN_FAILED_*` code → name. */
    fun scanFailureLabel(code: Int): String = when (code) {
        1 -> "already started"
        2 -> "application registration failed"
        3 -> "internal error"
        4 -> "feature unsupported"
        5 -> "out of hardware resources"
        6 -> "scanning too frequently"
        else -> "code $code"
    }

    /**
     * Raw dump text: scan state, then for each device (newest advert per address, up to [maxDevices], strongest
     * first) the platform's `ScanResult.toString()`, the parsed fields and every AD structure.
     */
    fun dump(adverts: List<BleAdvReading>, scan: BleScanInfo?, maxDevices: Int = 60): String = buildString {
        appendLine()
        appendLine(scanInfoLine(scan))
        val latest = adverts.groupBy { it.address }.map { (_, l) -> l.maxBy { it.timestampNs } }.sortedByDescending { it.rssiDbm?.value ?: Int.MIN_VALUE }
        appendLine("Adverts in this batch: ${adverts.size} from ${latest.size} devices (showing ${minOf(maxDevices, latest.size)})")
        for (a in latest.take(maxDevices)) {
            appendLine()
            appendLine("${a.address} rssi=${a.rssiDbm?.let { "${it.value} dBm" } ?: "— (${BleRssi.UNAVAILABLE}, not available)"} timestampNs=${a.timestampNs}")
            appendLine("  platform: ${a.platformText ?: "-"}")
            appendLine("  raw: ${a.rawBytes?.let { AdParser.hex(it) } ?: "-"}")
            if (a.name.isNullOrBlank() && a.cachedName.isNullOrBlank()) {
                BleIdentify.of(a, a.manufacturerData.map { it.companyId }, null)?.let {
                    appendLine("  Identified as (derived, not a name): ${it.label} [${it.basis}]")
                }
            }
            advertRows(a).forEach { (k, v) -> appendLine("  $k: $v") }
            structureRows(a).forEach { (k, v) -> appendLine("  AD $k: $v") }
            BeaconDecoder.decode(a.manufacturerData, a.serviceData).forEach { d ->
                appendLine("  ${d.format}: " + d.rows.joinToString("  ") { "${it.first}=${it.second}" })
            }
        }
    }
}
