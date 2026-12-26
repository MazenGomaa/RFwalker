package com.rfwalker.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import com.rfwalker.core.format.LogView
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.rfwalker.app.debug.DebugLogExporter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DebugLogViewModel @Inject constructor(val exporter: DebugLogExporter) : ViewModel()

/** Android's clipboard fails above roughly 1 MB, so Copy takes the newest part; the file is complete. */
private const val MAX_COPY_CHARS = 400_000

@Composable
fun DebugLogScreen(vm: DebugLogViewModel = hiltViewModel(), onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("Loading…") }

    suspend fun refresh() { text = vm.exporter.collect() }
    LaunchedEffect(Unit) { refresh() }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val clip = if (text.length > MAX_COPY_CHARS) text.takeLast(MAX_COPY_CHARS) else text
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("RF Walker log", clip))
                onMessage(if (text.length > MAX_COPY_CHARS) "Copied the newest part. Use Share file for all of it." else "Log copied.")
            }) { Text("Copy") }
            Button(onClick = {
                scope.launch {
                    val file = vm.exporter.writeFile(text)
                    shareFile(context, file)
                }
            }) { Text("Share file") }
            OutlinedButton(onClick = { scope.launch { refresh(); onMessage("Log refreshed.") } }) { Text("Refresh") }
        }
        // The screen shows only the newest lines (a big log made it jank); Copy and Share file still use the full log.
        var appOnly by rememberSaveable { mutableStateOf(true) }
        val view = remember(text, appOnly) { LogView.build(text, appOnly) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = appOnly, onClick = { appOnly = !appOnly }, label = { Text("App lines only") })
            Text(
                if (view.hiddenOlder > 0) "Newest lines shown; ${view.hiddenOlder} older in Share file" else "All lines shown",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val listState = rememberLazyListState()
        LaunchedEffect(view) { if (view.lines.isNotEmpty()) listState.scrollToItem(view.lines.size - 1) }
        val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        LazyColumn(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()), state = listState) {
            items(view.lines) { line -> Text(line, style = mono, softWrap = false) }
        }
    }
}

private fun shareFile(context: Context, file: java.io.File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.logs", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "RF Walker debug log")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Share RF Walker log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
