package com.rfwalker.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.app.ui.RecordingViewModel
import com.rfwalker.app.ui.ResultSummary
import com.rfwalker.core.format.Plural
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.SessionKind
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RECORD_RED = Color(0xFFE53935)
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH)

/** "m:ss" or "h:mm:ss". */
fun elapsedText(totalS: Long): String {
    val h = totalS / 3600; val m = (totalS % 3600) / 60; val s = totalS % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/** Top-bar indicator while recording: red dot + elapsed time; tap opens the Survey tab. */
@Composable
fun RecordingIndicator(a: RecordingState.Active, onClick: () -> Unit) {
    Row(
        Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(10.dp).background(if (a.paused) MaterialTheme.colorScheme.outline else RECORD_RED, CircleShape))
        Text(elapsedText(a.live.activeNs / 1_000_000_000L), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Chip(text: String, color: Color = MaterialTheme.colorScheme.tertiaryContainer) {
    Surface(shape = MaterialTheme.shapes.small, color = color) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** The compact live card: no chart (the timeline is build 19). */
@Composable
fun LiveCard(a: RecordingState.Active, vm: RecordingViewModel) {
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Int?>(null) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).background(if (a.paused) MaterialTheme.colorScheme.outline else RECORD_RED, CircleShape))
                Text(a.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Chip(if (a.kind == SessionKind.TIMED) "Timed" else "Log", MaterialTheme.colorScheme.secondaryContainer)
                if (a.lowPower) Chip("Low-power")
            }
            if (a.kind == SessionKind.TIMED) {
                val len = (a.lengthS ?: 1).coerceAtLeast(1)
                val remaining = a.remainingS ?: len
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { 1f - remaining.toFloat() / len }, modifier = Modifier.size(72.dp), strokeWidth = 6.dp,
                        )
                        Text("$remaining s", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Hold the phone as you normally would and stay still.", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::extend, enabled = len < 120) { Text("+15 s") }
                    TextButton(onClick = vm::cancel) { Text("Cancel", color = MaterialTheme.colorScheme.error) }
                }
            } else {
                Text(
                    elapsedText(a.live.activeNs / 1_000_000_000L) + if (a.paused) " · paused" else "",
                    style = MaterialTheme.typography.headlineSmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (a.paused) Button(onClick = vm::resume) { Text("Resume") }
                    else OutlinedButton(onClick = vm::pause) { Text("Pause") }
                    OutlinedButton(onClick = { scope.launch { editing = vm.markNow() } }) { Text("Mark") }
                    Button(onClick = vm::stop) { Text("Stop") }
                }
            }
            HorizontalDivider()
            if (a.live.targets.isEmpty()) {
                Text("Waiting for the first values…", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            a.live.targets.forEach { t -> ValueRow(t.label, "${t.valueText} · ${Plural.of(t.rowsStored, "row")}") }
            if (SourceId.BLE in a.sources && !a.lowPower) ValueRow("Bluetooth devices", a.live.bleDevices.toString())
            ValueRow("Rows stored", a.live.totalRows.toString())
            if (a.kind == SessionKind.LOG) {
                ValueRow("Markers", a.markers.size.toString())
                a.markers.forEach { m -> MarkerLine(m) { editing = m.number } }
            }
        }
    }
    editing?.let { n ->
        val current = a.markers.firstOrNull { it.number == n }?.note.orEmpty()
        MarkerNoteDialog(n, current, onDismiss = { editing = null }) { vm.setMarkerNote(n, it); editing = null }
    }
}

@Composable
private fun MarkerLine(m: MarkerEntity, onClick: () -> Unit) {
    val time = CLOCK.format(Instant.ofEpochMilli(m.wallMs).atZone(ZoneId.systemDefault()))
    Text(
        "#${m.number} $time" + (m.note?.let { " · $it" } ?: " · tap to add a note"),
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun MarkerNoteDialog(number: Int, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Marker $number") },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Note (optional)") },
                modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Skip") } },
    )
}

/** Shown when a recording ends: summary per target, Done, and Again for TIMED. */
@Composable
fun ResultCard(f: RecordingState.Finished, vm: RecordingViewModel) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Chip(if (f.kind == SessionKind.TIMED) "Timed" else "Log", MaterialTheme.colorScheme.surface)
            }
            val why = when (f.reason) {
                EndReason.TIMED_DONE -> "Finished"
                EndReason.STOPPED -> "Stopped"
                EndReason.INTERRUPTED -> "Interrupted"
            }
            ValueRow("Length", elapsedText(f.activeS) + " · " + why)
            val lines = ResultSummary.lines(f.stats)
            if (lines.isEmpty()) Text("No values were stored.", style = MaterialTheme.typography.bodyMedium)
            lines.forEach { ValueRow(it.label, it.value) }
            ResultSummary.cellExtras(f.stats).forEach { (label, text) -> ValueRow("$label cells", text) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::dismissResult) { Text("Done") }
                if (f.kind == SessionKind.TIMED) OutlinedButton(onClick = { vm.again(f) }) { Text("Again") }
            }
        }
    }
}

/**
 * On the Cellular and Wi-Fi screens during a low-power recording. **Faster while open** runs that source at its
 * normal rate until the screen is left (the recorder writes a rate_change event at both ends).
 */
@Composable
fun LowPowerBanner(id: SourceId, vm: RecordingViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val fast by vm.fastWhileOpen.collectAsStateWithLifecycle()
    val a = state as? RecordingState.Active
    DisposableEffect(id) { onDispose { vm.fastWhileOpen(id, false) } }
    if (a == null || !a.lowPower) return
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Low-power recording: 5 s updates", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("Faster while open", style = MaterialTheme.typography.labelMedium)
            Switch(checked = id in fast, onCheckedChange = { vm.fastWhileOpen(id, it) }, Modifier.padding(start = 8.dp))
        }
    }
}

/** Samsung's own background limit (One UI), outside the public API: shown on Survey once and on Battery & power. */
const val SAMSUNG_TIP =
    "Samsung: Settings > Battery > Background usage limits > Never sleeping apps > add RF Walker. " +
        "Otherwise One UI may stop the recording when the screen is off."

/** Samsung only, once after the battery dialog (information only). */
@Composable
fun SamsungTipCard(onOk: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Tip for long recordings", style = MaterialTheme.typography.titleSmall)
            Text(SAMSUNG_TIP, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onOk) { Text("OK") }
        }
    }
}
