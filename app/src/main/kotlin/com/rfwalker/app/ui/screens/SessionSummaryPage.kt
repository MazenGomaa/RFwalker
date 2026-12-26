package com.rfwalker.app.ui.screens

import androidx.compose.runtime.remember
import com.rfwalker.core.quality.ThresholdsAtStart
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.app.settings.LocalThresholds
import com.rfwalker.core.survey.SettingsSnapshot
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rfwalker.app.data.SessionCounts
import com.rfwalker.app.data.SessionDetail
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.TargetSummary
import com.rfwalker.core.cellular.MetricValue
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.gnss.GnssQuality
import com.rfwalker.core.survey.NO_SERVICE_KEY
import com.rfwalker.core.survey.SurveyMetric
import com.rfwalker.core.survey.TargetKey
import com.rfwalker.core.survey.metricKind
import kotlin.math.roundToInt

/** Summary page: flags, one card per target, measurement spacing, stored rows. */
@Composable
internal fun SessionSummaryPage(d: SessionDetail, recording: Boolean) {
    // Footer: thresholds at the session's start vs now; nothing for sessions recorded before build 23a.
    val now = LocalThresholds.current
    val atStart = remember(d.session.settingsSnapshotJson, now) {
        ThresholdsAtStart.lines(SettingsSnapshot.thresholds(d.session.settingsSnapshotJson), now)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (recording) item {
            Text("Recording… statistics are computed when it stops.", style = MaterialTheme.typography.bodyLarge)
        } else {
            item { FlagsCard(d) }
            if (d.targets.isEmpty()) item {
                Text("No statistics: this session has no readings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(d.targets, key = { it.key.text }) { TargetCard(it, d.session) }
        }
        item { RowsCard(d) }
        if (atStart.isNotEmpty()) item {
            Text(
                atStart.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FlagsCard(d: SessionDetail) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Flags", style = MaterialTheme.typography.titleMedium)
            if (d.flags.isEmpty()) {
                Text("No flags", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                d.flags.forEach { Text(it.text, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

internal fun targetTitle(key: TargetKey, s: SessionEntity): String = when (key) {
    is TargetKey.CellSim -> {
        val op = if (key.simNumber == 1) s.sim1Operator else s.sim2Operator
        "SIM ${key.simNumber}" + (op?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
    }
    TargetKey.WifiConnected -> "Wi-Fi (connected)"
    is TargetKey.WifiSsid -> "Wi-Fi “${key.ssid}”"
    is TargetKey.Ble -> "Bluetooth " + (SettingsSnapshot.starredBleName(s.settingsSnapshotJson, key.address)?.let { "“$it” · " } ?: "") + key.address
    TargetKey.Gnss -> "GNSS"
}

/** Quality colour of a target's primary median, or null when it has no class. */
internal fun primaryColor(t: TargetSummary, set: ThresholdSet): Color? {
    val m = t.primary ?: return null
    val median = m.median ?: return null
    val metric = SurveyMetric.fromCode(m.metric) ?: return null
    return when (t.key) {
        is TargetKey.CellSim -> metric.metricKind()?.let { set.quality().classify(MetricValue(it, median)).color() }
        TargetKey.WifiConnected, is TargetKey.WifiSsid ->
            set[ThresholdKey.WIFI_RSSI].classify(median.roundToInt().toDouble()).color()
        TargetKey.Gnss -> when (GnssQuality.of(median, set[ThresholdKey.GNSS_CN0])) {
            GnssQuality.EXCELLENT -> Color(0xFF43A047)
            GnssQuality.GOOD -> Color(0xFF9CCC65)
            GnssQuality.FAIR -> Color(0xFFFFB300)
            GnssQuality.POOR -> Color(0xFFEF5350)
            GnssQuality.NONE -> null
        }
        is TargetKey.Ble -> null
    }
}

private fun pct(v: Double): String = "${v.roundToInt()}%"

@Composable
private fun TargetCard(t: TargetSummary, s: SessionEntity) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(targetTitle(t.key, s), style = MaterialTheme.typography.titleMedium)
            val p = t.primary
            if (p == null || p.median == null) {
                Text("No primary value", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        valueText(p.median, p.unit), style = MaterialTheme.typography.headlineMedium,
                        color = primaryColor(t, LocalThresholds.current) ?: MaterialTheme.colorScheme.onSurface,
                    )
                    Text("${metricLabel(p.metric)} median", Modifier.padding(bottom = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (p.n < com.rfwalker.core.survey.SurveyStats.MIN_N) {
                    Text("Insufficient data (n < 3)", color = MaterialTheme.colorScheme.error)
                }
                Text(
                    "p10 ${valueText(p.p10, "")} · p90 ${valueText(p.p90, "")} · min ${valueText(p.min, "")} · max ${valueText(p.max, "")} · n ${p.n}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            t.others.forEach { o -> ValueRow(metricLabel(o.metric), "${valueText(o.median, o.unit)} (n ${o.n})") }
            t.cellular?.let { c ->
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                val share = c.ratSharePct.entries.sortedByDescending { it.value }
                    .joinToString(" · ") { (k, v) -> "${if (k == NO_SERVICE_KEY) "none" else k} ${pct(v)}" }
                ValueRow("RAT share", share.ifEmpty { MISSING })
                ValueRow("No service", pct(c.noServicePct))
                ValueRow("Cells", c.distinctCells.toString())
                ValueRow("Handovers", c.handovers.toString())
                ValueRow("Most seen PCI · channel", "${c.mostSeenPci ?: MISSING} · ${c.mostSeenChannel ?: MISSING}")
            }
            t.ssid?.let { x ->
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                ValueRow("Best BSSID", x.bestBssid?.let { "$it (${valueText(x.bestMedianDbm, "dBm")})" } ?: MISSING)
                ValueRow("BSSIDs seen", x.bssidsSeen.toString())
            }
        }
    }
}

@Composable
private fun RowsCard(d: SessionDetail) {
    val c: SessionCounts = d.counts
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (d.gaps.isNotEmpty()) {
                Text("Cellular measurements", style = MaterialTheme.typography.titleSmall)
                d.gaps.forEach { (sim, g) -> ValueRow("SIM $sim", gapText(g)) }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
            Text("Stored rows", style = MaterialTheme.typography.titleSmall)
            ValueRow("Readings", c.readings.toString())
            ValueRow("Cell samples", c.cellSamples.toString())
            ValueRow("Cell snapshots", c.cellSnapshots.toString())
            ValueRow("Wi-Fi APs", c.wifiAps.toString())
            ValueRow("Bluetooth", c.bleSeen.toString())
            ValueRow("GNSS satellites", c.gnssSats.toString())
            ValueRow("Events", c.events.toString())
            ValueRow("Markers", c.markers.toString())
        }
    }
}
