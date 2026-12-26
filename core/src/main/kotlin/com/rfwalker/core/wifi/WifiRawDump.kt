package com.rfwalker.core.wifi

import com.rfwalker.core.model.WifiApReading
import java.time.Instant

/**
 * Plain-text dump of one scan list with the raw platform values (width code, center frequencies, standard code,
 * capabilities string), so widths, 6 GHz and standards can be checked against the real S24 and saved as fixtures.
 */
object WifiRawDump {
    /** One line of everything the parser understood; "-" = element not sent. */
    fun beaconSummary(b: BeaconInfo): String {
        fun yn(v: Boolean?) = when (v) { true -> "yes"; false -> "no"; null -> "-" }
        val wps = b.wps?.let { w -> listOfNotNull(w.manufacturer, w.modelName, w.modelNumber, w.deviceName?.let { "\"$it\"" }, w.serialNumber?.let { "sn $it" }).joinToString(" ") }
        return listOf(
            "country=${b.countryCode?.let { "$it (${b.countryEnvironment ?: "?"})" } ?: "-"}",
            "txPower=${b.txPowerDbm?.let { "$it dBm" } ?: "-"} powerConstraint=${b.powerConstraintDb ?: "-"}",
            "streams ht=${b.htStreams ?: "-"} vht=${b.vhtStreams ?: "-"} he=${b.heStreams ?: "-"} eht=${b.eht}",
            "11k=${yn(b.neighborReport11k)} 11v=${yn(b.bssTransition11v)} 11r=${yn(b.fastRoaming11r)} interworking=${yn(b.interworking)} ftm=${yn(b.ftmResponder)}",
            "mldMac=${b.mldMac ?: "-"}",
            "wps=${wps?.ifBlank { null } ?: "-"}",
            "vendorOuis=${b.vendorOuis.ifEmpty { null }?.joinToString(",") ?: "-"}${b.chipVendorHint?.let { " (chip hint $it)" } ?: ""}",
        ).joinToString("  ")
    }

    fun format(wallMs: Long, elapsedNs: Long, measuredNs: Long?, aps: List<WifiApReading>, demo: Boolean): String = buildString {
        appendLine("RF Walker Wi-Fi raw dump")
        appendLine("Wall clock: ${Instant.ofEpochMilli(wallMs)}  (wallMs=$wallMs)")
        appendLine("Elapsed realtime: $elapsedNs ns")
        appendLine("Newest AP scan timestamp: ${measuredNs?.let { "$it ns" } ?: "-"}")
        if (demo) appendLine("DEMO MODE: values below are fake and must not be used as fixtures")
        appendLine("APs: ${aps.size}")
        appendLine("(ie lines: element id[/extension id], body length, body bytes in hex)")
        for (ap in aps.sortedByDescending { it.rssiDbm.value }) {
            appendLine()
            val f = ap.freqMhz.value.toInt()
            appendLine("ssid=${ap.ssid?.let { "\"$it\"" } ?: "null"} bssid=${ap.bssid}")
            appendLine("  rssi=${ap.rssiDbm.value} dBm  freq=$f MHz  channel=${WifiChannels.channelOf(f) ?: "-"}  band=${WifiChannels.bandOf(f)?.label ?: "-"}")
            appendLine("  widthCode=${ap.channelWidthCode} (${WifiChannels.widthMhz(ap.channelWidthCode) ?: "?"} MHz)  center0=${ap.centerFreq0Mhz}  center1=${ap.centerFreq1Mhz}")
            appendLine("  standardCode=${ap.standardCode} (${wifiStandardLabel(ap.standardCode)})  80211mc=${ap.is80211mcResponder}")
            appendLine("  capabilities=${ap.capabilities}  -> ${WifiSecurityParser.parse(ap.capabilities).label}")
            appendLine("  scanTimestampUs=${ap.scanTimestampUs ?: "-"}")
            val load = if (ap.bssLoadStationCount != null && ap.bssLoadUtilizationRaw != null) {
                "${ap.bssLoadStationCount} sta, ${ap.bssLoadUtilizationRaw}/255 (${BssLoad.pctOf(ap.bssLoadUtilizationRaw)} %)"
            } else "-"
            appendLine("  bssLoad=$load")
            appendLine("  securityTypes=" + (ap.securityTypes?.let { t -> "$t (${t.joinToString(", ") { securityTypeLabel(it) }})" } ?: "-"))
            appendLine("  mld=${ap.apMldMac ?: "-"} link=${ap.apMloLinkId ?: "-"} affiliated=${ap.affiliatedMloLinks ?: "-"}" +
                "  passpoint=${ap.passpoint} operator=${ap.operatorFriendlyName ?: "-"} venue=${ap.venueName ?: "-"}")
            if (ap.ies.isEmpty()) appendLine("  ies=none") else {
                appendLine("  parsed: ${beaconSummary(BeaconIes.parse(ap.ies))}")
                for (ie in ap.ies) {
                    val id = if (ie.id == BeaconIes.EXTENSION) "${ie.id}/${ie.idExt}" else "${ie.id}"
                    appendLine("  ie $id len ${ie.bytes.size}: " + ie.bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) })
                }
            }
        }
    }
}
