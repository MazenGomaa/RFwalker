package com.rfwalker.app.ui.capability

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.rfwalker.core.capability.CapabilitySummary
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.capability.AppRestarter
import com.rfwalker.app.capability.CapabilityEnv
import com.rfwalker.app.capability.pendingRestart
import com.rfwalker.core.capability.Area
import com.rfwalker.core.capability.CapabilityReport
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.FeatureKind
import com.rfwalker.core.capability.Override
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CHECK_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

/** "3 Dec 2026, 10:15" in the phone's time zone. */
fun checkTimeLabel(wallMs: Long): String = CHECK_TIME.format(Instant.ofEpochMilli(wallMs).atZone(ZoneId.systemDefault()))

/** Settings' Bluetooth note: unknown answers, or answers kept from the check of [carriedFromMs] (F22-4). */
fun bluetoothNoteTitle(unknownCount: Int, carriedFromMs: Long?): String = when {
    carriedFromMs == null -> bluetoothOffTitle(unknownCount)
    else -> "Bluetooth was off at the last check. Its Bluetooth answers are kept from the check of " +
        "${checkTimeLabel(carriedFromMs)}" + (if (unknownCount > 0) "; $unknownCount could not be checked." else ".")
}

/** True when the check ran on another Android version or app build than this one. */
fun softwareChanged(r: CapabilityReport, env: CapabilityEnv): Boolean = r.sdkInt != env.sdkInt || r.appVersion != env.appVersion

/**
 * Settings > Phone capabilities (build 22 task 4): the stored check and the owner's overrides, shown as the next app
 * start will apply them. Overrides and "Run the check again" are saved at once but apply only after a restart.
 */
@Composable
fun PhoneCapabilitiesScreen(demo: Boolean, recording: Boolean, vm: CapabilityViewModel = hiltViewModel()) {
    val saved by vm.saved.collectAsStateWithLifecycle()
    val p by vm.progress.collectAsStateWithLifecycle()
    val running by vm.holder.gate.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val env = vm.environment
    val s = saved ?: return Box(Modifier.fillMaxSize())
    val pending = pendingRestart(running, s.gate)

    // F22-4: answers the last check could not make because Bluetooth was off (unknown, or kept from an earlier check).
    val btOffCount = CapabilitySummary.bluetoothOffCount(s.gate.decisions)
    val carried = CapabilitySummary.carried(s.gate.decisions, s.report?.carriedFromMs.orEmpty())
    val btNote = btOffCount > 0 || carried.isNotEmpty()
    if (btNote) {
        RerunWhenBluetoothTurnsOn(isRunning = { vm.progress.value.running }, running = p.running) { vm.runCheck(save = true) }
    }
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    val canAskBt = canAskBluetooth()

    PhoneCapabilitySheet(
        model = env.model,
        sdkInt = env.sdkInt,
        progress = CheckProgress(running = p.running, done = Area.entries.toSet(), report = s.report, gate = s.gate),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        withTabRow = true,
        unknownActions = { area ->
            Text(
                if (area == Area.BLUETOOTH && btNote) "Needs Bluetooth on to check. See the note at the top."
                else "Android gave no answer. Run the check again to retry.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        rowTrailing = { f ->
            if (f.kind != FeatureKind.INFO) OverrideChip(s.overrides[f] ?: Override.AUTO) { vm.setOverride(f, it) }
        },
        banner = {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pending) RestartBanner(recording) { context.findActivity()?.let(AppRestarter::restart) }
                if (btNote) {
                    BluetoothOffBanner(
                        title = bluetoothNoteTitle(btOffCount, carried.values.minOrNull()),
                        canAsk = canAskBt,
                        enabled = !p.running,
                        onTurnOn = { runCatching { enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } },
                        onCheckAgain = { vm.runCheck(save = true) },
                    )
                }
                if (demo) Note("Demo mode is on: nothing is cut while it is on.")
                CheckInfo(s.report, env, p.running) { vm.runCheck(save = true) }
            }
        },
    )
}

@Composable
private fun RestartBanner(recording: Boolean, onRestart: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("Changes apply after RF Walker restarts.", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onRestart, enabled = !recording) {
                    Icon(Icons.Filled.RestartAlt, null)
                    Text("Restart now", Modifier.padding(start = 6.dp))
                }
                if (recording) {
                    Text("Stop the recording first.", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun CheckInfo(report: CapabilityReport?, env: CapabilityEnv, checking: Boolean, onRunCheck: () -> Unit) {
    Column {
        if (report == null) {
            Text("No valid check stored. Every feature is on.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                "Last check: ${checkTimeLabel(report.wallMs)} · Android API ${report.sdkInt} · app ${report.appVersion}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (softwareChanged(report, env)) {
                Text(
                    "Phone software changed since the last check.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        OutlinedButton(onClick = onRunCheck, enabled = !checking, modifier = Modifier.padding(top = 6.dp)) {
            Text(if (checking) "Checking…" else "Run the check again")
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val OVERRIDE_TEXT = mapOf(
    Override.AUTO to ("Auto" to "Follow the check"),
    Override.ON to ("On" to "Always on, even if the check says no"),
    Override.OFF to ("Off" to "Always off"),
)

/** The per-row Auto / On / Off choice: a compact button that opens a menu (three segments do not fit beside a title). */
@Composable
private fun OverrideChip(current: Override, onPick: (Override) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(OVERRIDE_TEXT.getValue(current).first)
            Icon(Icons.Filled.ArrowDropDown, "Change")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Override.entries.forEach { o ->
                val (title, meaning) = OVERRIDE_TEXT.getValue(o)
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(title, style = MaterialTheme.typography.bodyLarge)
                            Text(meaning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = { open = false; if (o != current) onPick(o) },
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Settings row subtitle: "2 cut · last check 3 Dec 2026, 10:15" (the running gate's cuts). */
fun capabilitiesSummary(cut: List<Feature>, report: CapabilityReport?): String {
    val cutText = if (cut.isEmpty()) "Nothing cut" else "${cut.size} cut"
    return cutText + " · " + (report?.let { "last check ${checkTimeLabel(it.wallMs)}" } ?: "no check stored")
}
