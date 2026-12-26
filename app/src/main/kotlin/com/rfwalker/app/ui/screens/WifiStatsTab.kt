package com.rfwalker.app.ui.screens

import com.rfwalker.app.settings.LocalThresholds
import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.format.Plural
import com.rfwalker.core.quality.RangeLabels
import com.rfwalker.core.quality.ThresholdKey
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rfwalker.app.ui.WifiUiState
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.wifi.ChannelLoad
import com.rfwalker.core.wifi.WifiBand
import com.rfwalker.core.wifi.WifiStats
import com.rfwalker.core.wifi.WifiStatsSummary

private val BucketColors = mapOf(
    Quality.EXCELLENT to Color(0xFF66BB6A),
    Quality.GOOD to Color(0xFFD4E157),
    Quality.FAIR to Color(0xFFFFA726),
    Quality.POOR to Color(0xFFEF5350),
)

/** Counts from the newest scan only (APs not seen in it are left out), like Best channel. */
@Composable
internal fun StatsTab(state: WifiUiState) {
    val present = state.aps.filter { it.missingForSec == null }.map { it.latest }
    val wifiT = LocalThresholds.current[ThresholdKey.WIFI_RSSI]
    val s = remember(present, state.link, wifiT) { WifiStats.summarize(present, state.link, wifiT) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OverviewCard(s)
        ChannelsCard(s)
        s.yourNetwork?.let { n ->
            StatCard("Your network") {
                Line("ch ${n.channel} (${n.band.label}) · ${n.coChannelAps} other${if (n.coChannelAps == 1) "" else "s"} on it · ${n.overlappingAps} overlap")
                Line("Strongest other overlapping: ${n.strongestOtherDbm?.let { "$it dBm" } ?: MISSING}")
            }
        }
        SignalCard(s, wifiT)
        StatCard("Security, standards and widths") {
            Line("Security: " + countsText(s.security.mapKeys { it.key.label }))
            Line("Standard: " + countsText(s.standards))
            Line("Width: " + countsText(s.widthsMhz.mapKeys { "${it.key} MHz" }))
            Line("802.11mc (RTT) responders: ${s.mcResponders}")
        }
    }
}

@Composable
private fun OverviewCard(s: WifiStatsSummary) {
    StatCard("Overview") {
        Text(
            "${Plural.of(s.networkCount, "network")} · ${Plural.of(s.apCount, "access point")} · ${s.hiddenCount} hidden",
            style = MaterialTheme.typography.bodyLarge,
        )
        Line(WifiBand.entries.joinToString(" · ") { "${it.label} ${s.apsPerBand[it] ?: 0}" })
        if (s.multiApSsids.isNotEmpty()) {
            Line("Same network on several APs: " + s.multiApSsids.entries.sortedByDescending { it.value }
                .joinToString(", ") { "${it.key} ×${it.value}" })
        }
        s.reportedClients?.let { Line("Clients reported by APs: $it") }
    }
}

@Composable
private fun ChannelsCard(s: WifiStatsSummary) {
    var bandIndex by rememberSaveable { mutableIntStateOf(0) }
    val band = WifiBand.entries[bandIndex.coerceIn(0, WifiBand.entries.lastIndex)]
    val occ = s.occupancy.getValue(band)
    StatCard("Channels") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WifiBand.entries.forEachIndexed { i, b -> FilterChip(selected = band == b, onClick = { bandIndex = i }, label = { Text(b.label) }) }
        }
        if ((s.apsPerBand[band] ?: 0) == 0) {
            // Nothing seen: one line instead of a list of "free" rows.
            Text("No ${band.label} networks seen in the latest scan.", style = MaterialTheme.typography.bodyLarge)
            Line("All ${occ.channels.size} channels are free as far as this phone can see.")
        } else {
            Text("Occupied ${occ.occupied} of ${occ.channels.size} · Free ${occ.free}", style = MaterialTheme.typography.bodyLarge)
            Line("Free = no network this phone can see. Interference that is not Wi-Fi is invisible here.")
            occ.channels.forEach { ChannelRow(it) }
        }
    }
}

@Composable
private fun ChannelRow(c: ChannelLoad) {
    val free = c.overlappingAps == 0
    Column(Modifier.alpha(if (free) 0.45f else 1f)) {
        val parts = buildList {
            add("ch ${c.channel}")
            if (free) add("free") else {
                add("${c.primaryAps} on it")
                add("${c.overlappingAps} overlap")
                c.strongestDbm?.let { add("$it dBm") }
            }
            c.meanUtilizationPct?.let { add("busy $it % (${c.utilizationReporters} AP${if (c.utilizationReporters == 1) "" else "s"})") }
        }
        Text(parts.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
        val frac = c.interferenceDbm?.let { ((it.toFloat() + 100f) / 80f).coerceIn(0.03f, 1f) } ?: 0f
        Box(Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(frac).height(4.dp).background(MaterialTheme.colorScheme.primary))
        }
    }
}

@Composable
private fun SignalCard(s: WifiStatsSummary, t: Thresholds) {
    val ranges = RangeLabels.of(t, "dBm")
    StatCard("Signal strength of all APs") {
        Line("How many access points are received at each RSSI level.")
        val total = s.signal.values.sum()
        if (total > 0) {
            Row(Modifier.fillMaxWidth().height(14.dp)) {
                Quality.entries.forEach { b ->
                    val n = s.signal[b] ?: 0
                    if (n > 0) Box(Modifier.weight(n.toFloat()).height(14.dp).background(BucketColors.getValue(b)))
                }
            }
        }
        Quality.entries.forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(BucketColors.getValue(b)))
                Box(Modifier.width(6.dp))
                Column {
                    Text("${b.label()}: ${s.signal[b] ?: 0}", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "${ranges.getValue(b)} dBm",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun countsText(m: Map<String, Int>): String =
    if (m.isEmpty()) MISSING else m.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.key} ${it.value}" }

@Composable
private fun StatCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Line(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
