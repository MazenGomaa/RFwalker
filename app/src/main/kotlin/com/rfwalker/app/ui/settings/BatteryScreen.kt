package com.rfwalker.app.ui.settings

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import com.rfwalker.app.ui.screens.SAMSUNG_TIP
import com.rfwalker.core.power.PowerCheck
import com.rfwalker.core.power.PowerChecks
import com.rfwalker.core.power.PowerInputs
import com.rfwalker.core.survey.PowerSaveNote

/** Reads the phone's power state (all public API 28, below minSdk 30). */
fun readPowerInputs(context: Context): PowerInputs {
    val pm = context.getSystemService(PowerManager::class.java)
    val lm = context.getSystemService(LocationManager::class.java)
    val am = context.getSystemService(ActivityManager::class.java)
    return PowerInputs(
        ignoringBatteryOptimizations = pm?.isIgnoringBatteryOptimizations(context.packageName) == true,
        powerSaveOn = pm?.isPowerSaveMode == true,
        locationPowerSaveMode = pm?.locationPowerSaveMode ?: PowerSaveNote.MODE_NO_CHANGE,
        locationOn = lm?.isLocationEnabled == true,
        backgroundRestricted = am?.isBackgroundRestricted == true,
        samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true),
    )
}

/**
 * The power state, read again on resume (a system dialog or Settings page returns) and when Power saving or the
 * Location switch changes from the quick settings panel (no resume then, see F23a-1).
 */
@Composable
fun rememberPowerInputs(): PowerInputs {
    val context = LocalContext.current
    var inputs by remember { mutableStateOf(readPowerInputs(context)) }
    LifecycleResumeEffect(Unit) {
        inputs = readPowerInputs(context)
        onPauseOrDispose { }
    }
    LifecycleStartEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { inputs = readPowerInputs(context) }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
            addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onStopOrDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return inputs
}

/** Settings > Battery & power (build 23b): what can stop or thin out a long recording, each with its system page. */
@Composable
fun BatteryScreen() {
    val context = LocalContext.current
    val i = rememberPowerInputs()
    val problems = PowerChecks.toCheck(i)
    fun open(intent: Intent) { runCatching { context.startActivity(intent) } }
    val pkg = Uri.parse("package:${context.packageName}")

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(PowerChecks.summary(i), style = MaterialTheme.typography.titleLarge)
        CheckRow(
            "Battery optimization",
            if (i.ignoringBatteryOptimizations) "Not optimized: RF Walker may keep recording in the background."
            else "Optimized: Android may stop a long recording.",
            ok = PowerCheck.BATTERY_OPTIMIZATION !in problems,
            button = "Allow",
        ) { open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)) }
        CheckRow(
            "Power saving",
            if (!i.powerSaveOn) "Off"
            else PowerSaveNote.of(true, i.locationPowerSaveMode, gnssSelected = true)?.short
                ?: "On (location not limited)",
            ok = PowerCheck.POWER_SAVING !in problems,
            button = "Open",
        ) { open(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
        CheckRow(
            "Location",
            if (i.locationOn) "On" else "Off: cell info, Wi-Fi scans and GNSS need it.",
            ok = PowerCheck.LOCATION !in problems,
            button = "Open",
        ) { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        CheckRow(
            "Background restriction",
            if (i.backgroundRestricted) "Restricted: Android limits RF Walker in the background." else "Not restricted",
            ok = PowerCheck.BACKGROUND_RESTRICTION !in problems,
            button = "App info",
        ) { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        if (i.samsung) {
            HorizontalDivider(Modifier.padding(top = 12.dp))
            Text("Tip for long recordings", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
            Text(
                SAMSUNG_TIP, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** ✓ or ! icon, the state in words, and the system page button only when something is to check. */
@Composable
private fun CheckRow(title: String, state: String, ok: Boolean, button: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.Error,
            contentDescription = if (ok) "Fine" else "To check",
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!ok) TextButton(onClick = onOpen) { Text(button) }
    }
}
