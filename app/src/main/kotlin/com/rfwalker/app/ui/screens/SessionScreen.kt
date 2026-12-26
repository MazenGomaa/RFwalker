package com.rfwalker.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.data.SessionDetail
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.ui.SessionUi
import com.rfwalker.app.ui.SessionViewModel
import com.rfwalker.core.survey.EndReason
import kotlinx.coroutines.launch

private val SESSION_TABS = listOf("Summary", "Timeline", "SIMs", "Markers")

/** One recorded session as a full screen (route `session/{id}`): header, then swipe pages. */
@Composable
fun SessionScreen(onBack: () -> Unit, onExport: (Long) -> Unit = {}, vm: SessionViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    when (val u = ui) {
        SessionUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        SessionUi.Gone -> LaunchedEffect(Unit) { onBack() }
        is SessionUi.Recording -> SessionContent(u.detail, recording = true, vm, onExport)
        is SessionUi.Ready -> SessionContent(u.detail, recording = false, vm, onExport)
    }
}

@Composable
private fun SessionContent(d: SessionDetail, recording: Boolean, vm: SessionViewModel, onExport: (Long) -> Unit) {
    val page by vm.page.collectAsStateWithLifecycle()
    val markers by vm.markers.collectAsStateWithLifecycle()
    val focus by vm.focusNs.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = page) { SESSION_TABS.size }
    val scope = rememberCoroutineScope()
    // The pager follows a page change from the ViewModel ("Show on timeline") and reports swipes back.
    // Only the settled page is written back: writing currentPage mid-animation restarted the first effect, which
    // cancelled the animation and left the pager stuck between two pages.
    LaunchedEffect(page) { if (pager.settledPage != page) pager.animateScrollToPage(page) }
    LaunchedEffect(pager.settledPage) { vm.page.value = pager.settledPage }

    Column(Modifier.fillMaxSize()) {
        SessionHeader(d.session, d.paused, recording, vm, onExport)
        ScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 0.dp) {
            SESSION_TABS.forEachIndexed { i, title ->
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }) {
                    Text(
                        title, Modifier.padding(vertical = 12.dp, horizontal = 4.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                        color = if (pager.currentPage == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, verticalAlignment = Alignment.Top) { p ->
            when (p) {
                0 -> SessionSummaryPage(d, recording)
                1 -> SessionTimelinePage(d, markers, focus, onFocusUsed = { vm.focusNs.value = null })
                2 -> SessionSimsPage(d)
                else -> SessionMarkersPage(markers, d.session.startElapsedNs, onEditNote = vm::setMarkerNote, onShow = vm::showOnTimeline)
            }
        }
    }
}

@Composable
private fun SessionHeader(s: SessionEntity, paused: List<LongRange>, recording: Boolean, vm: SessionViewModel, onExport: (Long) -> Unit) {
    var dialog by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable { dialog = "rename" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(s.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Filled.Edit, contentDescription = "Rename", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Session menu") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    // The session being recorded cannot be exported or deleted (stop it first).
                    DropdownMenuItem(
                        text = { Text(if (recording) "Export (stop recording first)" else "Export") },
                        enabled = !recording,
                        onClick = { menu = false; onExport(s.id) },
                    )
                    DropdownMenuItem(
                        text = { Text(if (recording) "Delete (stop recording first)" else "Delete") },
                        enabled = !recording,
                        onClick = { menu = false; dialog = "delete" },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            KindChip(s.kind)
            if (recording) StateChip("Recording")
            if (s.endReason == EndReason.INTERRUPTED.name) StateChip("Interrupted")
            if (s.lowPower) StateChip("Low-power")
            if (s.settingsSnapshotJson.contains("\"demo\":true")) StateChip("Demo")
        }
        Text(
            "${startText(s.startWallMs)} · ${durationText(s, paused)}",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.notes.isNotBlank()) {
                Text(s.notes, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = { dialog = "notes" }) { Text(if (s.notes.isBlank()) "Add notes" else "Notes") }
        }
    }

    when (dialog) {
        "rename" -> TextDialog("Rename", s.name, singleLine = true, onDismiss = { dialog = null }) { vm.rename(it); dialog = null }
        "notes" -> TextDialog("Notes", s.notes, singleLine = false, onDismiss = { dialog = null }) { vm.setNotes(it); dialog = null }
        "delete" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Delete session") },
            text = { Text("Delete '${s.name}' and all its readings? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(); dialog = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
        )
    }
}
