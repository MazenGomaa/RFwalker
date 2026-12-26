package com.rfwalker.app.permissions

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import com.rfwalker.app.debug.RfwLog

private fun allGranted(context: Context, permissions: List<String>): Boolean =
    permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

private fun isLocationEnabled(context: Context): Boolean =
    context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

private fun openLocationSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * Shows [content] only once everything [feature] needs is granted and, if required, the system
 * location service is on. Otherwise it shows a one-line rationale with a way forward:
 * ask, or (after a denial, when Android may no longer show its prompt) open the app settings.
 * Never throws; a denial just keeps the rationale on screen.
 */
@Composable
fun PermissionGate(feature: Feature, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val permissions = remember(feature) { feature.permissions() }
    var granted by remember(feature) { mutableStateOf(allGranted(context, permissions)) }
    var locationOn by remember { mutableStateOf(isLocationEnabled(context)) }
    var askedOnce by rememberSaveable(feature) { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askedOnce = true
        granted = allGranted(context, permissions)
        RfwLog.i("Permission result for $feature: granted=$granted, asked=$permissions")
    }

    // The owner may change permissions or the location switch in Settings and come back.
    LifecycleResumeEffect(feature) {
        granted = allGranted(context, permissions)
        locationOn = isLocationEnabled(context)
        onPauseOrDispose { }
    }

    // The location switch can also change from the quick settings panel without leaving the app (F23a-1).
    LifecycleStartEffect(feature) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                locationOn = isLocationEnabled(context)
                RfwLog.i("Location switch changed: on=$locationOn ($feature)")
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(LocationManager.MODE_CHANGED_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onStopOrDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    when {
        !granted -> GateCard(
            title = "${feature.title} needs permission",
            body = feature.rationale,
        ) {
            Button(onClick = { launcher.launch(permissions.toTypedArray()) }) { Text("Grant permission") }
            if (askedOnce) OutlinedButton(onClick = { openAppSettings(context) }) { Text("Open settings") }
        }

        feature.needsLocationService && !locationOn -> GateCard(
            title = "Location is turned off",
            body = "Android returns empty ${feature.title} results while the location service is off.",
        ) {
            Button(onClick = { openLocationSettings(context) }) { Text("Turn on location") }
        }

        else -> content()
    }
}

@Composable
private fun GateCard(title: String, body: String, actions: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
        }
    }
}
