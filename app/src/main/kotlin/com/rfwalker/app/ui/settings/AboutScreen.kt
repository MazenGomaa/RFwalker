package com.rfwalker.app.ui.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rfwalker.app.BuildConfig
import com.rfwalker.app.ui.capability.HOW_IT_WORKS
import com.rfwalker.app.ui.capability.LocalOpenCapabilities
import com.rfwalker.core.format.LicenseEntry
import com.rfwalker.core.format.Licenses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val FONT_KEY = "font.ibm-plex-sans"

/** "RF Walker 0.0.1 · abc1234", the Settings row summary. */
fun aboutSummary(): String = "RF Walker ${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_HASH}"

/** "—" for a debug build (no build time is stamped there). */
private fun buildTimeText(): String =
    if (BuildConfig.BUILD_TIME_MS <= 0L) "—"
    else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(BuildConfig.BUILD_TIME_MS))

/** `Build.SOC_MODEL` is API 31+; older phones show "—". */
private fun socText(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.ifBlank { "—" } else "—"

/** Settings > About: app and build, this phone, how the app works, and the licenses of what it ships. */
@Composable
fun AboutScreen() {
    val context = LocalContext.current
    val openCapabilities = LocalOpenCapabilities.current
    val licenses by produceState(emptyList<LicenseEntry>()) {
        value = withContext(Dispatchers.IO) {
            runCatching { Licenses.parse(context.assets.open("licenses/libraries.tsv").bufferedReader().use { it.readText() }) }
                .getOrDefault(emptyList())
        }
    }
    var showFont by remember { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("RF Walker", style = MaterialTheme.typography.titleLarge)
        Line("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        Line("Built", buildTimeText())
        Line("Commit", BuildConfig.GIT_HASH)

        Section("This phone")
        Line("Model", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        Line("Chipset", socText())
        OutlinedButton(onClick = openCapabilities, Modifier.padding(top = 8.dp)) { Text("Phone capabilities") }

        Section("How it works")
        HOW_IT_WORKS.forEach { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium) }

        Section("Licenses")
        if (licenses.isEmpty()) Text("—", Modifier.padding(top = 6.dp))
        licenses.forEach { e ->
            val tappable = e.key == FONT_KEY
            Column(
                Modifier.fillMaxWidth()
                    .then(if (tappable) Modifier.clickable { showFont = true } else Modifier)
                    .padding(vertical = 6.dp),
            ) {
                Text(e.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (tappable) "${e.license} · tap to read" else e.license,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(e.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (showFont) {
        val text by produceState("…") {
            value = withContext(Dispatchers.IO) {
                runCatching { context.assets.open("licenses/IBM-Plex-Sans-OFL.txt").bufferedReader().use { it.readText() } }
                    .getOrDefault("—")
            }
        }
        AlertDialog(
            onDismissRequest = { showFont = false },
            confirmButton = { TextButton(onClick = { showFont = false }) { Text("Close") } },
            title = { Text("IBM Plex Sans") },
            text = {
                Text(
                    text, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
        )
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 16.dp))
    Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun Line(label: String, value: String) {
    Text("$label: $value", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
}
