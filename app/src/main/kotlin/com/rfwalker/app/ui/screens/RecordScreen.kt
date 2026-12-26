package com.rfwalker.app.ui.screens

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.recording.PowerSaveState
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.app.recording.StartRequest
import com.rfwalker.app.ui.PreCheckRules
import com.rfwalker.app.ui.RecordingViewModel
import com.rfwalker.core.source.SourceId
import com.rfwalker.app.ui.capability.LocalFeatureGate
import com.rfwalker.core.capability.allowedSources
import com.rfwalker.core.survey.SessionKind
import com.rfwalker.core.survey.TIMED_LENGTH_MAX_S
import com.rfwalker.core.survey.TIMED_LENGTH_MIN_S

internal fun sourceName(id: SourceId) = when (id) {
    SourceId.CELLULAR -> "Cellular (both SIMs)"
    SourceId.WIFI -> "Wi-Fi"
    SourceId.BLE -> "Bluetooth"
    SourceId.GNSS -> "GNSS"
    else -> id.name
}

/**
 * Build 19: full Record screen (replaces the pre-check bottom sheet). TIMED or LOG, name, length (TIMED), sources,
 * Low-power. On the first recording it asks for the notification permission and shows the system battery-optimisation
 * dialog once, then starts and calls [onStarted]. The content scrolls; Start stays pinned at the bottom.
 */
@Composable
fun RecordScreen(onStarted: () -> Unit, vm: RecordingViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val saved by vm.lastSources.collectAsStateWithLifecycle()
    val lastLen by vm.lastTimedLengthS.collectAsStateWithLifecycle()
    val lastLowPower by vm.lastLowPower.collectAsStateWithLifecycle()
    val rateSettings by vm.rateSettings.collectAsStateWithLifecycle()
    val batteryAsked by vm.batteryAsked.collectAsStateWithLifecycle()
    val throttled by vm.wifiThrottled.collectAsStateWithLifecycle()
    val recState by vm.state.collectAsStateWithLifecycle()
    val starred by vm.starredCount.collectAsStateWithLifecycle()

    var kind by remember { mutableStateOf(SessionKind.TIMED) }
    var name by remember { mutableStateOf(vm.defaultName(SessionKind.TIMED)) }
    var nameEdited by remember { mutableStateOf(false) }
    var lengthS by remember(lastLen) { mutableIntStateOf(lastLen) }
    // Sources the capability check cut are not offered (and not sent: the manager drops them too).
    val allowed = LocalFeatureGate.current.allowedSources()
    var sources by remember(saved, allowed) { mutableStateOf((PreCheckRules.initialSources(saved) intersect allowed).ifEmpty { allowed }) }
    var lowPower by remember(lastLowPower) { mutableStateOf(lastLowPower ?: false) }
    var started by remember { mutableStateOf(false) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var notifGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))
    }
    val locationGranted = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    fun doStart() {
        if (started) return // one start per screen, also if a launcher result arrives twice
        started = true
        vm.start(StartRequest(kind, name.trim(), if (kind == SessionKind.TIMED) lengthS else null, sources, lowPower))
        onStarted()
    }
    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { doStart() }
    fun afterNotification() {
        val pm = context.getSystemService(PowerManager::class.java)
        if (batteryAsked == false && !pm.isIgnoringBatteryOptimizations(context.packageName)) {
            vm.setBatteryAsked()
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            runCatching { batteryLauncher.launch(i) }.onFailure { doStart() }
        } else {
            doStart()
        }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notifGranted = ok
        afterNotification()
    }
    val alreadyRecording = recState is RecordingState.Active && !started

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(SessionKind.TIMED to "Timed", SessionKind.LOG to "Log").forEachIndexed { i, (k, label) ->
                    SegmentedButton(
                        selected = kind == k,
                        onClick = {
                            kind = k
                            if (!nameEdited) name = vm.defaultName(k)
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(label) }
                }
            }
            Text(
                if (kind == SessionKind.TIMED) "Records for a set time, then stores the statistics."
                else "Records until you press Stop. Pause, Resume and Mark while it runs.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = name, onValueChange = { name = it; nameEdited = true }, singleLine = true,
                label = { Text("Name") }, modifier = Modifier.fillMaxWidth(),
            )
            if (kind == SessionKind.TIMED) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Length", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    OutlinedButton(onClick = { lengthS = (lengthS - 5).coerceAtLeast(TIMED_LENGTH_MIN_S) },
                        enabled = lengthS > TIMED_LENGTH_MIN_S) { Text("−5") }
                    Text("$lengthS s", Modifier.width(56.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { lengthS = (lengthS + 5).coerceAtMost(TIMED_LENGTH_MAX_S) },
                        enabled = lengthS < TIMED_LENGTH_MAX_S) { Text("+5") }
                }
            }
            val gnssOn = SourceId.GNSS in sources && !(lowPower && SourceId.GNSS in PreCheckRules.offInLowPower(starred))
            PowerSaveNoteText(gnssOn)
            Text("Sources", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            PreCheckRules.RECORDABLE.filter { it in allowed }.forEach { id ->
                val offByLowPower = lowPower && id in PreCheckRules.offInLowPower(starred)
                SwitchRow(
                    sourceName(id) + if (offByLowPower) " (off in low-power)" else "",
                    checked = id in sources && !offByLowPower,
                    enabled = !offByLowPower,
                ) { on -> sources = if (on) sources + id else sources - id }
            }
            if (SourceId.WIFI in sources && throttled && !lowPower) {
                Text("Wi-Fi: about 1 Wi-Fi scan in 30 s (Android limit); the connected link is read every second.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            SwitchRow("Low-power", checked = lowPower, enabled = true) { lowPower = it }
            PreCheckRules.lowPowerNotes(lowPower, starred, rateSettings).forEach {
                Text("· $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!notifGranted) {
                Text("No notification: use the app to stop.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            if (!locationGranted) {
                Text("Location permission is missing: cellular, Wi-Fi and GNSS give no values, and the recording " +
                    "may stop when the screen turns off.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            if (alreadyRecording) {
                Text("A recording is already running. Stop it on the Survey tab first.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        HorizontalDivider()
        Button(
            onClick = {
                if (!notifGranted && Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                else afterNotification()
            },
            enabled = !alreadyRecording && !started && PreCheckRules.canStart(sources, name, lowPower, starred) && batteryAsked != null,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        ) { Text("Start") }
    }
}

/** F20b-1: Power saving note, re-read when Power saving changes while this screen shows. */
@Composable
private fun PowerSaveNoteText(gnssOn: Boolean) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { tick++ }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    val note = remember(tick, gnssOn) { PowerSaveState.note(context, gnssOn) } ?: return
    Text(note.long, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** The whole row toggles (label included); the [Switch] only shows the state. */
@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
