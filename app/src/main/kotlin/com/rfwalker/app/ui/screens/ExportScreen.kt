package com.rfwalker.app.ui.screens

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.ui.ExportInfo
import com.rfwalker.app.ui.ExportUiState
import com.rfwalker.app.ui.ExportViewModel
import com.rfwalker.core.format.ByteSize
import com.rfwalker.core.format.Plural
import java.io.File
import java.util.Locale

/** Export screen: the selected sessions, the positions switch, progress, and Share / Save to… pinned at the bottom. */
@Composable
fun ExportScreen(vm: ExportViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val positions by vm.includePositions.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.saveTo(uri)
    }
    LaunchedEffect(vm) {
        vm.pending.collect { (action, file) ->
            when (action) {
                ExportViewModel.Action.SHARE -> shareZip(context, file)
                ExportViewModel.Action.SAVE -> saver.launch(file.name)
            }
        }
    }

    val s = state
    when (s) {
        ExportUiState.Loading -> return
        is ExportUiState.Empty -> {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nothing to export", style = MaterialTheme.typography.titleLarge)
                if (s.droppedRecording) Text("The session being recorded is not exported.", style = MaterialTheme.typography.bodyMedium)
            }
            return
        }
        else -> Unit
    }
    val info: ExportInfo = when (s) {
        is ExportUiState.Ready -> s.info
        is ExportUiState.Building -> s.info
        is ExportUiState.Built -> s.info
        is ExportUiState.Failed -> s.info
        else -> return
    }
    val building = s is ExportUiState.Building

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Text(
                    Plural.of(info.sessions.size, "session"),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (info.droppedRecording) {
                    Text("The session being recorded is not exported.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            items(info.sessions, key = { it.id }) { se ->
                Column {
                    Text(se.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(se.kind.lowercase().replaceFirstChar { it.uppercase() }, durationText(se, info.paused[se.id].orEmpty()), startText(se.startWallMs)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("≈ " + String.format(Locale.ROOT, "%,d", info.totalRows) + " rows", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "ZIP of CSV files (UTF-8, Excel and pandas ready), sessions.json and a README.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (info.hasPositions) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Include GNSS positions", style = MaterialTheme.typography.bodyLarge)
                        Text("Adds gnss_fixes.csv with latitude and longitude.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = positions, onCheckedChange = vm::setIncludePositions, enabled = !building)
                }
            }
            item { StatusBlock(s, vm) }
        }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = { vm.build(ExportViewModel.Action.SAVE) }, enabled = !building, modifier = Modifier.weight(1f)) { Text("Save to…") }
            Button(onClick = { vm.build(ExportViewModel.Action.SHARE) }, enabled = !building, modifier = Modifier.weight(1f)) { Text("Share") }
        }
    }
}

@Composable
private fun StatusBlock(s: ExportUiState, vm: ExportViewModel) {
    when (s) {
        is ExportUiState.Building -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val p = s.progress
            val frac = if (p == null || p.rowsTotal <= 0) 0f else (p.rowsDone.toFloat() / p.rowsTotal).coerceIn(0f, 1f)
            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (p == null) "Starting…" else "Writing ${p.file} · ${(frac * 100).toInt()} %",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = vm::cancel) { Text("Cancel") }
            }
        }
        is ExportUiState.Built -> Column {
            Text(
                "${s.file.name} · ${ByteSize.label(s.sizeBytes)} · " + String.format(Locale.ROOT, "%.1f s", s.tookMs / 1000.0),
                style = MaterialTheme.typography.bodyMedium,
            )
            s.message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("Save failed")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        is ExportUiState.Failed -> Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        else -> Unit
    }
}

private fun shareZip(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.logs", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/zip"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "RF Walker export")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Share RF Walker export").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
