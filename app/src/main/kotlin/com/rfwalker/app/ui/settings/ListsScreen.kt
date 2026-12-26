package com.rfwalker.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.ui.MainViewModel
import com.rfwalker.core.format.Plural

/** "2 watched · 3 starred", or "None" when both lists are empty: the Settings row summary. */
fun listsSummary(watched: Int, starred: Int): String =
    if (watched == 0 && starred == 0) "None"
    else Plural.of(watched, "watched", "watched") + " · " + Plural.of(starred, "starred", "starred")

/**
 * Settings > Watched & starred (build 23b): watched Wi-Fi networks and starred Bluetooth devices, from DataStore only,
 * so entries show whether in range or not. [onRemoved] shows "Removed <name>" with an Undo that calls the lambda.
 */
@Composable
fun ListsScreen(vm: MainViewModel, onRemoved: (label: String, undo: () -> Unit) -> Unit) {
    val ssids by vm.watchedSsids.collectAsStateWithLifecycle()
    val stars by vm.starredList.collectAsStateWithLifecycle()

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Watched networks", style = MaterialTheme.typography.titleLarge)
        if (ssids.isEmpty()) EmptyText("Watch a network from the Wi-Fi list.")
        ssids.sorted().forEach { ssid ->
            EntryRow(ssid, null, null) {
                vm.setSsidWatched(ssid, false)
                onRemoved(ssid) { vm.setSsidWatched(ssid, true) }
            }
        }

        HorizontalDivider(Modifier.padding(top = 16.dp))
        Text("Starred Bluetooth devices", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
        if (stars.isEmpty()) EmptyText("Star a device on its Bluetooth card.")
        stars.forEach { d ->
            val title = d.name ?: "Unnamed"
            EntryRow(title, d.address, if (d.kind?.rotates == true) "rotating address" else null) {
                vm.setStarred(d, false)
                onRemoved(title) { vm.setStarred(d, true) }
            }
        }
    }
}

@Composable
private fun EmptyText(text: String) {
    Text(
        text, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun EntryRow(title: String, detail: String?, tag: String?, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            val sub = listOfNotNull(detail, tag).joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TextButton(onClick = onRemove) { Text("Remove") }
    }
}
