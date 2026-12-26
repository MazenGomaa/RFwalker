package com.rfwalker.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.rfwalker.app.data.MarkerEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH)

/** Markers page: one row per marker; tap the note to edit it; "Show on timeline" centres the Timeline page on it. */
@Composable
internal fun SessionMarkersPage(
    markers: List<MarkerEntity>,
    startElapsedNs: Long,
    onEditNote: (Int, String?) -> Unit,
    onShow: (Long) -> Unit,
) {
    var editing by remember { mutableStateOf<MarkerEntity?>(null) }
    if (markers.isEmpty()) {
        Text("No markers. Use Mark while recording a Log.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(markers, key = { it.number }) { m ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "#${m.number} · ${sinceStart(m.elapsedNs, startElapsedNs)} · ${CLOCK.format(Instant.ofEpochMilli(m.wallMs).atZone(ZoneId.systemDefault()))}",
                                Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                            )
                            TextButton(onClick = { onShow(m.elapsedNs) }) { Text("Show on timeline") }
                        }
                        val note = m.note
                        Text(
                            note ?: "Add a note",
                            Modifier.fillMaxWidth().clickable { editing = m }.padding(vertical = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = if (note == null) FontStyle.Italic else FontStyle.Normal,
                            color = if (note == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
    editing?.let { m ->
        TextDialog("Marker ${m.number} note", m.note.orEmpty(), singleLine = false, onDismiss = { editing = null }) {
            onEditNote(m.number, it); editing = null
        }
    }
}
