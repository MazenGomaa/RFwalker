package com.rfwalker.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.ui.SourcesViewModel
import com.rfwalker.app.ui.SurveyViewModel
import com.rfwalker.app.ui.RecordingViewModel
import com.rfwalker.app.ui.tabDragSwipe
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.core.survey.EndReason
import android.os.Build
import androidx.compose.material3.Button
import androidx.compose.material.icons.filled.FiberManualRecord
import com.rfwalker.core.cellular.headline
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.WifiApReading

/**
 * Phase 4: the Survey tab is the list of recording sessions (no rooms; design 2026-11-09). Build 17: list, rename,
 * notes, delete, filter. Build 18: Record, live card, result card. Build 19: a row opens the session
 * screen (the session sheet is gone) and Record opens the Record screen (no sheets left). Demo mode keeps the preview card.
 */
@Composable
fun SurveyScreen(
    onOpenSession: (Long) -> Unit,
    onCompare: (List<Long>) -> Unit,
    onExport: (List<Long>) -> Unit,
    onRecord: () -> Unit,
    vm: SurveyViewModel = hiltViewModel(),
    sources: SourcesViewModel = hiltViewModel(),
    rec: RecordingViewModel = hiltViewModel(),
) {
    val recState by rec.state.collectAsStateWithLifecycle()
    val batteryAsked by rec.batteryAsked.collectAsStateWithLifecycle()
    val tipShown by rec.samsungTipShown.collectAsStateWithLifecycle()
    val activeId = (recState as? RecordingState.Active)?.sessionId
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val total by vm.totalCount.collectAsStateWithLifecycle()
    val loaded by vm.isLoaded.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val selecting = selected.isNotEmpty()
    // Back leaves selection mode first.
    BackHandler(enabled = selecting) { vm.onBack() }

    LazyColumn(
        Modifier.fillMaxSize().tabDragSwipe(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            if (selecting) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${selected.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = vm::clearSelection) { Text("Cancel") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val ids = sessions.map { it.id }.filter { it in selected }
                        vm.clearSelection()
                        onExport(ids)
                    }, enabled = selected.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Export") }
                    Button(onClick = {
                        // Compare in list order (newest first), the order the owner sees.
                        val ids = sessions.map { it.id }.filter { it in selected }
                        vm.clearSelection()
                        onCompare(ids)
                    }, enabled = selected.size >= 2, modifier = Modifier.weight(1f)) { Text("Compare") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sessions", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Button(onClick = onRecord, enabled = recState !is RecordingState.Active) {
                        Icon(Icons.Filled.FiberManualRecord, contentDescription = null)
                        Text("Record", Modifier.padding(start = 6.dp))
                    }
                }
                if (total >= 1) {
                    Text(
                        "Long-press a session to select sessions to compare or export.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        when (val st = recState) {
            is RecordingState.Active -> item(key = "live") { LiveCard(st, rec) }
            is RecordingState.Finished -> item(key = "result") { ResultCard(st, rec) }
            RecordingState.Idle -> Unit
        }
        if (batteryAsked == true && tipShown == false && Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            item(key = "tip") { SamsungTipCard(onOk = rec::setSamsungTipShown) }
        }
        if (total > 0) item {
            OutlinedTextField(
                value = filter,
                onValueChange = { vm.filter.value = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Filter by name or notes") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (filter.isNotEmpty()) IconButton(onClick = { vm.filter.value = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Clear filter")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
        }
        if (loaded && total == 0) item {
            Text("No sessions yet. Tap Record to start one.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (total > 0 && sessions.isEmpty()) item {
            Text("No session matches \"${filter.trim()}\".", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(sessions, key = { it.id }) { s ->
            SessionRow(
                s, paused[s.id].orEmpty(), recording = s.id == activeId, selecting = selecting, checked = s.id in selected,
                onClick = { if (!vm.toggleSelect(s.id)) onOpenSession(s.id) },
                onLongClick = { vm.longPress(s.id) },
            )
        }
        if (demo) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::createDemoSessions) { Text("Create 8 demo sessions") }
                    OutlinedButton(onClick = vm::addDemoSession) { Text("Add empty") }
                }
            }
            item { SamplePreview(sources) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    s: SessionEntity, paused: List<LongRange>, recording: Boolean, selecting: Boolean, checked: Boolean, onClick: () -> Unit, onLongClick: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // A recording session cannot be compared, so it gets no checkbox.
                if (selecting && !recording) Checkbox(checked = checked, onCheckedChange = null)
                Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (recording) StateChip("Recording")
                if (s.endReason == EndReason.INTERRUPTED.name) StateChip("Interrupted")
                KindChip(s.kind)
            }
            Text(
                "${startText(s.startWallMs)} · ${durationText(s, paused)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val firstLine = s.notes.lineSequence().firstOrNull()?.trim().orEmpty()
            if (firstLine.isNotEmpty()) {
                Text(firstLine, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SamplePreview(vm: SourcesViewModel) {
    HoldSource(vm.cellular, "ui.survey")
    HoldSource(vm.wifi, "ui.survey")
    HoldSource(vm.gnss, "ui.survey")
    val cells by latestBatch(vm.cellular)
    val aps by latestBatch(vm.wifi)
    val sats by latestBatch(vm.gnss)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Live preview (demo data)", style = MaterialTheme.typography.titleLarge)
            cells?.items?.sortedBy { it.slotIndex }?.forEach {
                val h = it.headline()
                ValueRow("SIM ${it.slotIndex + 1} ${h?.rat?.name ?: "—"} RSRP", h?.signal?.rsrpDbm.label())
            }
            val best = aps?.items?.filterIsInstance<WifiApReading>()?.maxByOrNull { it.rssiDbm.value }
            ValueRow("Best Wi-Fi", if (best == null) "—" else "${best.ssid ?: "(hidden)"} ${best.rssiDbm.label()}")
            ValueRow("GNSS satellites used", sats?.items?.filterIsInstance<GnssSatReading>()?.filter { it.usedInFix }?.distinctBy { it.constellation to it.svid }?.size?.toString() ?: "—")
        }
    }
}
