package com.rfwalker.app.ui.capability

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.R
import com.rfwalker.app.permissions.firstRunPermissions
import com.rfwalker.app.permissions.rowGranted
import com.rfwalker.app.permissions.visibleRows
import com.rfwalker.core.capability.Area
import com.rfwalker.core.capability.CapabilitySummary
import androidx.compose.material.icons.filled.BluetoothDisabled

/** Also shown in Settings > About. */
val HOW_IT_WORKS: List<String> = listOf(
    "Reads the radios through public Android APIs only: no root, no hidden APIs, no service menus.",
    "Never guesses a value. \"—\" means the phone didn't give one.",
    "Stores readings raw, with time and source. Bands, frequencies and quality words are worked out from them.",
    "Your position is stored with recordings only if you turn on Settings > Survey > Store GNSS position.",
    "Nothing leaves the phone unless you export it.",
)

/**
 * Shown once, before the first screen, on a fresh install: Permissions → This phone → How RF Walker works → Start
 * (design 2026-12-03). No radio starts before Start (the radio screens are not composed). Nothing is saved before
 * Start, so killing the app shows the flow again next start.
 */
@Composable
fun FirstRunFlow(vm: CapabilityViewModel) {
    val p by vm.progress.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step-- }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
            StepDots(step, 3)
            when (step) {
                0 -> PermissionsStep(onNext = { step = 1 })
                1 -> PhoneStep(vm, p, onBack = { step = 0 }, onNext = { step = 2 })
                else -> HowItWorksStep(p, onBack = { step = 1 }, onStart = vm::finishFirstRun)
            }
        }
    }
}

/** A step's body (scrolls) above its button row (pinned). */
@Composable
private fun ColumnScope.StepLayout(body: @Composable ColumnScope.() -> Unit, buttons: @Composable RowScope.() -> Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), content = body)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        content = buttons,
    )
}

/** The launcher icon drawn from its two adaptive layers (painterResource cannot draw an adaptive mipmap). */
@Composable
private fun AppIcon() {
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
        // The adaptive foreground is 108 dp with a 72 dp safe zone: scale so the safe zone fills the box.
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(84.dp))
    }
}

/** Screen 0: asks once for every permission the tabs use. A denial never blocks the flow. */
@Composable
private fun ColumnScope.PermissionsStep(onNext: () -> Unit) {
    val context = LocalContext.current
    val sdk = Build.VERSION.SDK_INT
    val rows = remember { visibleRows(sdk) }
    fun grantedNow(): Set<String> = firstRunPermissions(sdk)
        .filter { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }.toSet()
    var granted by remember { mutableStateOf(grantedNow()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        granted = grantedNow()
    }
    val allGranted = rows.all { rowGranted(it, sdk, granted) }
    val answered = asked || allGranted

    StepLayout(
        body = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon()
                Spacer(Modifier.width(16.dp))
                Text("RF Walker", style = MaterialTheme.typography.headlineMedium)
            }
            Spacer(Modifier.height(12.dp))
            Text("Measures every radio on this phone.", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(28.dp))
            Text("RF Walker needs these to read the radios:", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            rows.forEach { row ->
                val ok = rowGranted(row, sdk, granted)
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        when {
                            ok -> Icon(
                                Icons.Filled.CheckCircle, "Allowed", tint = MaterialTheme.colorScheme.primary,
                            )
                            asked -> Icon(
                                Icons.Filled.Cancel, "Not allowed", tint = MaterialTheme.colorScheme.error,
                            )
                            else -> Box(
                                Modifier.size(10.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
                            )
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(row.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (asked && !ok) "Not allowed. The tab will ask again." else row.why,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        buttons = {
            if (answered) {
                Button(onClick = onNext) { Text("Next") }
            } else {
                TextButton(onClick = onNext) { Text("Not now") }
                Button(onClick = { launcher.launch(firstRunPermissions(sdk).toTypedArray()) }) { Text("Allow access") }
            }
        },
    )
}

/** First-run banner title: features left unchecked because Bluetooth was off. */
fun bluetoothOffTitle(count: Int): String =
    "Bluetooth is off: $count ${if (count == 1) "feature" else "features"} can't be checked yet."

/**
 * Shown right under the strip while Bluetooth-dependent features could not be checked, so the ask is visible at once.
 * Settings uses it with its own [title] for answers kept from an earlier check (F22-4).
 */
@Composable
internal fun BluetoothOffBanner(
    title: String,
    canAsk: Boolean,
    enabled: Boolean,
    onTurnOn: () -> Unit,
    onCheckAgain: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        shape = RoundedCornerShape(12.dp),
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.BluetoothDisabled, null)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Text(
                if (canAsk) "Android only answers these while Bluetooth is on. Turn it on and the check runs again."
                else "Android only answers these while Bluetooth is on. Turn it on from quick settings and the check runs again.",
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canAsk) Button(onClick = onTurnOn, enabled = enabled) { Text("Turn on Bluetooth") }
                TextButton(onClick = onCheckAgain, enabled = enabled) { Text("Check again") }
            }
        }
    }
}

/**
 * Screen 1: runs the check when it opens and shows [PhoneCapabilitySheet]. Turning Bluetooth on while it shows (enable
 * dialog or quick settings) reruns the check on the adapter's STATE_ON broadcast; nothing is saved until Start.
 */
/**
 * While composed: calls [rerun] when the Bluetooth adapter reaches STATE_ON (enable dialog or quick settings). A
 * broadcast during a running check is kept and run when that check ends ([rerun] is ignored while one runs).
 */
@Composable
internal fun RerunWhenBluetoothTurnsOn(isRunning: () -> Boolean, running: Boolean, rerun: () -> Unit) {
    val context = LocalContext.current
    var rerunWanted by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        if (!running && rerunWanted) {
            rerunWanted = false
            rerun()
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) != BluetoothAdapter.STATE_ON) return
                if (isRunning()) rerunWanted = true else rerun()
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
}

/** Whether the app may show the system "turn on Bluetooth" dialog (Android 12+ needs BLUETOOTH_CONNECT). */
@Composable
internal fun canAskBluetooth(): Boolean {
    val context = LocalContext.current
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
}

@Composable
private fun ColumnScope.PhoneStep(vm: CapabilityViewModel, p: CheckProgress, onBack: () -> Unit, onNext: () -> Unit) {
    LaunchedEffect(Unit) { if (p.report == null && !p.running) vm.runCheck() }
    RerunWhenBluetoothTurnsOn(isRunning = { vm.progress.value.running }, running = p.running) { vm.runCheck() }
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    val canAskBt = canAskBluetooth()
    val btOffCount = CapabilitySummary.bluetoothOffCount(p.gate?.decisions)

    PhoneCapabilitySheet(
        model = vm.environment.model,
        sdkInt = vm.environment.sdkInt,
        progress = p,
        modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
        unknownActions = { area ->
            // Bluetooth-off unknowns are handled by the banner under the strip (owner, 2026-12-03: the button at the
            // bottom of the Bluetooth group was below the fold, so it looked like the app never asked).
            if (area == Area.BLUETOOTH && btOffCount > 0) {
                Text(
                    "Needs Bluetooth on to check. See the note at the top.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                TextButton(onClick = { vm.runCheck() }, enabled = !p.running) { Text("Check again") }
            }
        },
        banner = {
            if (btOffCount > 0) {
                BluetoothOffBanner(
                    title = bluetoothOffTitle(btOffCount),
                    canAsk = canAskBt,
                    enabled = !p.running,
                    onTurnOn = { runCatching { enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } },
                    onCheckAgain = { vm.runCheck() },
                )
            }
        },
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = onBack) { Text("Back") }
        Spacer(Modifier.weight(1f))
        Button(onClick = onNext, enabled = p.report != null && !p.running) { Text("Next") }
    }
}

/** Screen 2: how the app treats data. Start saves the check and the first-run flag, then opens Cellular. */
@Composable
private fun ColumnScope.HowItWorksStep(p: CheckProgress, onBack: () -> Unit, onStart: () -> Unit) {
    StepLayout(
        body = {
            Text("How RF Walker works", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(20.dp))
            HOW_IT_WORKS.forEach { paragraph ->
                Text(paragraph, Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "You can see this check again in Settings > Phone capabilities.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        buttons = {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Spacer(Modifier.weight(1f))
            Button(onClick = onStart, enabled = p.report != null) { Text("Start") }
        },
    )
}

/** Three dots: filled for the current and past steps. */
@Composable
private fun StepDots(step: Int, count: Int) {
    Row(
        Modifier.semantics { contentDescription = "Step ${step + 1} of $count" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(count) { i ->
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier.size(8.dp).clip(CircleShape)
                    .background(if (i <= step) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.3f)),
            )
        }
    }
}
