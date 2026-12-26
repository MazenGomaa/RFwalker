package com.rfwalker.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.RttResult
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.track.TrackTarget
import com.rfwalker.core.wifi.RttStats
import com.rfwalker.core.wifi.BeaconIes
import com.rfwalker.core.wifi.BssLoad
import com.rfwalker.core.wifi.MacVendor
import com.rfwalker.core.wifi.OuiTable
import com.rfwalker.core.wifi.PhyRate
import com.rfwalker.core.wifi.WifiChannels
import com.rfwalker.core.wifi.securityTypeLabel
import java.util.Locale

/** Rows for one AP. A null value means the AP or the platform did not give it. */
internal fun apDetailRows(ap: WifiApReading, oui: OuiTable, rtt: List<RttResult> = emptyList()): List<Pair<String, String?>> {
    val b = BeaconIes.parse(ap.ies)
    fun yn(v: Boolean?) = when (v) { true -> "yes"; false -> "no"; null -> MISSING }
    val vendor = when (val v = oui.lookup(ap.bssid)) {
        is MacVendor.Known -> v.name
        MacVendor.Randomized -> "Randomized or virtual MAC (no vendor)"
        MacVendor.Unknown -> if (oui.size == 0) null else "Not in the IEEE list"
        null -> null
    }
    val widthMhz = WifiChannels.widthMhz(ap.channelWidthCode)
    val maxRate = PhyRate.maxMbps(ap.standardCode, widthMhz, b.spatialStreams)
    val streams = b.spatialStreams?.let { best ->
        "$best (" + listOfNotNull(b.heStreams?.let { "HE $it" }, b.vhtStreams?.let { "VHT $it" }, b.htStreams?.let { "HT $it" }).joinToString(" · ") + ")"
    }
    val wps = b.wps
    return listOf(
        "Vendor (BSSID)" to vendor,
        "Router (WPS)" to wps?.let { listOfNotNull(it.manufacturer, it.modelName, it.modelNumber).joinToString(" ").ifBlank { null } },
        "WPS device name" to wps?.deviceName,
        "WPS serial" to wps?.serialNumber,
        "Chip vendor (hint)" to b.chipVendorHint,
        "Country" to b.countryCode?.let { c -> b.countryEnvironment?.let { "$c ($it)" } ?: c },
        "AP TX power" to b.txPowerDbm?.let { "$it dBm (as the AP reports it)" },
        "Power constraint" to b.powerConstraintDb?.let { "$it dB" },
        "Spatial streams" to streams,
        "Max PHY rate" to maxRate?.let { String.format(Locale.ROOT, "%.0f Mbps (theoretical)", it) },
        "Fast roaming" to if (b.neighborReport11k == null && b.bssTransition11v == null && b.fastRoaming11r == null) null
            else "11k ${yn(b.neighborReport11k)} · 11v ${yn(b.bssTransition11v)} · 11r ${yn(b.fastRoaming11r)}",
        "Wi-Fi 7 (EHT)" to if (b.eht) "yes" else null,
        "Multi-link (MLO)" to (ap.apMldMac ?: b.mldMac)?.let { mld ->
            "MLD $mld" + (ap.apMloLinkId?.let { " · link $it" } ?: "") + (ap.affiliatedMloLinks?.let { " · $it links" } ?: "")
        },
        "Security types" to ap.securityTypes?.takeIf { it.isNotEmpty() }?.joinToString(", ") { securityTypeLabel(it) },
        "Passpoint" to if (ap.passpoint) listOfNotNull("yes", ap.operatorFriendlyName, ap.venueName).joinToString(" · ") else null,
        "Interworking" to b.interworking?.let { yn(it) },
        "BSS Load" to ap.bssLoadStationCount?.let { sta ->
            ap.bssLoadUtilizationRaw?.let { raw -> "$sta clients · busy ${BssLoad.pctOf(raw)} %" }
        },
        "RTT responder" to listOfNotNull(
            "802.11mc".takeIf { ap.is80211mcResponder }, "802.11az".takeIf { ap.is80211azResponder },
        ).joinToString(" · ").ifEmpty { "no" },
    ) + rttRows(rtt) + listOf(
        "FTM responder bit" to b.ftmResponder?.let { yn(it) },
        "Vendor elements" to b.vendorOuis.ifEmpty { null }?.joinToString(", "),
        "Elements in beacon" to if (ap.ies.isEmpty()) null else "${ap.ies.size}",
    )
}

/** RTT rows: derived median and spread first (labelled), then the newest raw result. Empty when never ranged. */
internal fun rttRows(rtt: List<RttResult>): List<Pair<String, String?>> {
    if (rtt.isEmpty()) return emptyList()
    val s = RttStats.summarize(rtt)
    val last = s.latest
    return listOf(
        "Distance (RTT, median)" to s.medianMm?.let { m ->
            RttStats.metres(m) + (s.spreadMm?.let { " · spread ${RttStats.metres(it)}" } ?: "")
        },
        "RTT results" to "${s.successes} ok of ${s.samples} (last ${RttStats.WINDOW})",
        "Last RTT" to last?.let { r ->
            if (r.status != RttResult.STATUS_SUCCESS) RttStats.statusLabel(r.status)
            else listOfNotNull(
                r.distanceMm?.let { RttStats.metres(it) + (r.distanceStdDevMm?.let { sd -> " ± ${RttStats.metres(sd)}" } ?: "") },
                r.rssiDbm?.let { "$it dBm" },
                if (r.attempted != null && r.successful != null) "${r.successful}/${r.attempted} frames" else null,
                // Each label only from its own getter; "false" from one never implies the other.
                listOfNotNull("11mc".takeIf { r.is80211mc == true }, "11az".takeIf { r.is80211az == true })
                    .joinToString("+").ifEmpty { null },
            ).joinToString(" · ")
        },
        "Measured on" to last?.let { r ->
            listOfNotNull(
                r.freqMhz?.let { "$it MHz" },
                r.bandwidthCode?.let { WifiChannels.widthMhz(it) }?.let { "$it MHz wide" },
            ).joinToString(" · ").ifEmpty { null }
        },
        "AP location (LCI)" to last?.lciHex,
        "AP address (LCR)" to last?.lcrHex,
    )
}

/** Expanded part of an AP card. Empty rows are hidden behind a button so the card stays compact. */
@Composable
internal fun ApDetails(ap: WifiApReading, oui: OuiTable, rtt: List<RttResult> = emptyList()) {
    var showEmpty by rememberSaveable { mutableStateOf(false) }
    val rows = remember(ap, oui, rtt) { apDetailRows(ap, oui, rtt) }
    val empty = rows.count { it.second == null }
    val onTrack = LocalOpenTrack.current
    Column(Modifier.padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onTrack(TrackTarget.WifiAp(ap.bssid)) }) { Text("Track") }
        }
        rows.forEach { (label, value) ->
            if (value != null || showEmpty) ValueRow(label, value ?: MISSING)
        }
        if (empty > 0) {
            TextButton(onClick = { showEmpty = !showEmpty }) {
                Text(if (showEmpty) "Hide empty fields" else "Show $empty empty fields", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
