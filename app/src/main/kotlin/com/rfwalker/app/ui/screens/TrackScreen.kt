package com.rfwalker.app.ui.screens

import com.rfwalker.app.settings.LocalThresholds
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.ui.TrackUi
import com.rfwalker.app.ui.TrackViewModel
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.track.TrackBeep
import com.rfwalker.core.track.TrackMode
import com.rfwalker.core.track.TrackRange
import com.rfwalker.core.track.TrackTarget

/**
 * One shared Track screen for a BLE device, a Wi-Fi AP, a cell or a GNSS signal. Holds its radio's source while
 * shown; never records. The beep is off when the screen opens and stops when it is left or the app goes to the
 * background.
 */
@Composable
fun TrackScreen(vm: TrackViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val target = ui.target
    val source = vm.source
    if (target == null || source == null) {
        Text("Unknown Track target.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        return
    }
    HoldSource(source, "ui.track")
    val status by source.status.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = 16.dp)) {
        // Throttling is shown once, with the seconds, in the status line under the value (build 20b, F20-3).
        if (status !is SourceStatus.Throttled) StatusBanner(status, radioName(target))
        TrackContent(target, ui, vm::setMode)
    }
}

private fun radioName(t: TrackTarget) = when (t) {
    is TrackTarget.Ble -> "Bluetooth"
    is TrackTarget.WifiAp -> "Wi-Fi"
    is TrackTarget.Cell -> "Cellular"
    is TrackTarget.GnssSat -> "GNSS"
}

private fun waitingTitle(t: TrackTarget) = when (t) {
    is TrackTarget.Ble -> t.address
    is TrackTarget.WifiAp -> t.bssid
    is TrackTarget.Cell -> "SIM ${t.simNumber} ${t.rat.name} " + (t.pci?.let { "PCI $it" } ?: t.cellId?.let { "CID $it" } ?: "") +
        (t.channel?.let { " · ch $it" } ?: "")
    is TrackTarget.GnssSat -> "Satellite ${t.svid} (${t.band.label})"
}

@Composable
private fun TrackContent(t: TrackTarget, ui: TrackUi, onMode: (TrackMode) -> Unit) {
    var beep by remember { mutableStateOf(false) }
    val lifeState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val foreground = lifeState.isAtLeast(Lifecycle.State.STARTED)
    val v = ui.value
    val smoothed = ui.samples.lastOrNull()?.smoothed
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val thresholds = LocalThresholds.current
    val quality = smoothed?.let { trackQuality(t, it, thresholds) }
    val valueColor = when {
        ui.stale -> grey.copy(alpha = 0.6f)
        quality != null -> quality.second
        else -> grey
    }
    // A stale value is the last one received, not a live one: greyed and silent.
    Beeper(on = beep && foreground && !ui.stale && smoothed != null, intervalMs = smoothed?.let { TrackBeep.intervalMs(t, it) } ?: 1500L)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Text(v?.label ?: waitingTitle(t), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(v?.detail ?: "Not seen yet", style = MaterialTheme.typography.labelMedium, color = grey)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
            Text(
                smoothed?.let { f1(it) } ?: MISSING,
                style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold, color = valueColor,
            )
            Text(" ${t.unit}", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium, color = if (ui.stale) valueColor else Color.Unspecified)
            Column(Modifier.weight(1f).padding(bottom = 6.dp), horizontalAlignment = Alignment.End) {
                Text(
                    when { quality == null -> MISSING; ui.stale -> "Last value"; else -> quality.first },
                    style = MaterialTheme.typography.titleMedium, color = if (quality == null) Color.Unspecified else valueColor,
                )
            }
        }
        if (v != null) {
            Text(
                "raw ${f1(v.raw)} ${t.unit} · ${secondsAgo(ui.nowNs, v.measuredNs)} · smoothed α ${ui.mode.alpha}",
                style = MaterialTheme.typography.labelMedium, color = grey,
            )
        }
        if (ui.stale && ui.notSeenS != null) {
            Text(
                "Not seen for ${ui.notSeenS} s" + if (t is TrackTarget.Ble) " (a rotating address cannot be followed)" else "",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            )
        }
        ui.statusLine?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, color = grey) }
        val range = TrackRange.fit(TrackRange.of(t), ui.samples.flatMap { listOf(it.raw, it.smoothed) })
        ValueGraph(ui.samples, ui.nowNs, range, trackEdges(t, thresholds), Modifier.fillMaxWidth().height(180.dp).padding(top = 12.dp))
        GraphKey()
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrackMode.entries.forEach { m ->
                FilterChip(selected = ui.mode == m, onClick = { onMode(m) }, label = { Text(m.label) })
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { beep = !beep }.padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Beep", style = MaterialTheme.typography.titleMedium)
                Text("Faster when stronger", style = MaterialTheme.typography.labelMedium, color = grey)
            }
            Switch(checked = beep, onCheckedChange = { beep = it })
        }
        Text(
            "Not recorded: Track shows live values only. Use Survey > Record to keep them.",
            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelMedium, color = grey,
        )
    }
}
