package com.rfwalker.app.ui.screens

import com.rfwalker.app.ui.settings.ratesSummary
import com.rfwalker.app.ui.settings.aboutSummary
import com.rfwalker.app.ui.settings.listsSummary
import com.rfwalker.app.ui.settings.rememberPowerInputs
import com.rfwalker.core.power.PowerChecks
import com.rfwalker.core.format.ByteSize

import androidx.compose.runtime.LaunchedEffect

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.settings.ThemeMode
import com.rfwalker.app.ui.MainViewModel
import com.rfwalker.app.ui.capability.CapabilityViewModel
import com.rfwalker.app.ui.capability.capabilitiesSummary
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.hilt.navigation.compose.hiltViewModel
import com.rfwalker.core.format.Plural

/** Groups follow docs/10-ui.md: small items inline, larger ones open a sub-screen from a NavRow. */
@Composable
fun SettingsScreen(
    vm: MainViewModel,
    onOpenCapabilities: () -> Unit = {},
    onOpenThresholds: () -> Unit = {},
    onOpenRates: () -> Unit = {},
    onOpenLists: () -> Unit = {},
    onOpenBattery: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    capVm: CapabilityViewModel = hiltViewModel(),
) {
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val keepOn by vm.keepScreenOn.collectAsStateWithLifecycle()
    val gate by capVm.holder.gate.collectAsStateWithLifecycle()
    val saved by capVm.saved.collectAsStateWithLifecycle()
    val thresholds by vm.thresholds.collectAsStateWithLifecycle()
    val rates by vm.rateSettings.collectAsStateWithLifecycle()
    val watched by vm.watchedSsids.collectAsStateWithLifecycle()
    val stars by vm.starredList.collectAsStateWithLifecycle()

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Group("Demo mode")
        SwitchRow("Demo mode", "Fake radios with drifting values, for the emulator and screen testing.", demo, vm::setDemoMode)

        Group("Display")
        Text("Theme", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(selected = theme == mode, onClick = { vm.setTheme(mode) }, label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) })
            }
        }
        SwitchRow("Keep screen on", "Applies to the live screens only.", keepOn, vm::setKeepScreenOn)

        Group("Cellular display offset")
        Text(
            "Shifts the dBm values on the Cellular tab to line up with the Samsung service menu (*#0011#). " +
                "Shown as \"adjusted\" next to the raw value. Raw dumps and stored readings are never changed. 0 = off.",
            Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val offsets by vm.cellOffsets.collectAsStateWithLifecycle()
        listOf(0, 1).forEach { slot ->
            val db = offsets[slot] ?: 0
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("SIM ${slot + 1} (slot $slot)", style = MaterialTheme.typography.bodyLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.setCellOffset(slot, db - 1) }) { Text("−") }
                    Text(String.format(java.util.Locale.ROOT, "%+d dB", db), style = MaterialTheme.typography.titleLarge)
                    OutlinedButton(onClick = { vm.setCellOffset(slot, db + 1) }) { Text("+") }
                }
            }
        }

        Group("Survey")
        val storeGnss by vm.storeGnssPosition.collectAsStateWithLifecycle()
        SwitchRow(
            "Store GNSS position",
            "Off: latitude and longitude are never saved with recordings.",
            storeGnss, vm::setStoreGnssPosition,
        )

        HorizontalDivider(Modifier.padding(top = 16.dp))
        val edited = thresholds.edited().size
        NavRow("Quality thresholds", if (edited == 0) "Defaults" else "$edited edited", onOpenThresholds)
        NavRow("Rates & sources", ratesSummary(rates), onOpenRates)
        NavRow("Watched & starred", listsSummary(watched.size, stars.size), onOpenLists)
        NavRow("Battery & power", PowerChecks.summary(rememberPowerInputs()), onOpenBattery)
        NavRow("Phone capabilities", capabilitiesSummary(gate.cut(), saved?.report), onOpenCapabilities)
        NavRow("About", aboutSummary(), onOpenAbout)

        Group("Storage")
        val storage by vm.storage.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { vm.refreshStorage() }
        val st = storage
        Text(
            if (st == null) "Database: …" else "Database: ${ByteSize.label(st.dbBytes)} (${Plural.of(st.sessions, "session")})",
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge,
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (st == null) "Export cache: …" else "Export cache: ${ByteSize.label(st.exportCacheBytes)}",
                Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedButton(onClick = vm::clearExportCache, enabled = (st?.exportCacheBytes ?: 0L) > 0L) { Text("Clear export cache") }
        }
        Text(
            "Delete sessions on the Survey tab to free database space.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Group("Diagnostics")
        val keepLog by vm.keepDebugLog.collectAsStateWithLifecycle()
        val logBytes by vm.savedLogBytes.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { vm.refreshSavedLog() }
        SwitchRow("Keep a debug log", "Off: the app stops writing log lines. Raw dumps still work.", keepLog, vm::setKeepDebugLog)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val b = logBytes
            Text(
                if (b == null) "Saved log files: …" else "Saved log files: ${ByteSize.label(b)}",
                Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedButton(onClick = vm::deleteSavedLog, enabled = (b ?: 0L) > 0L) { Text("Delete log") }
        }
    }
}

@Composable
private fun Group(title: String) {
    HorizontalDivider(Modifier.padding(top = 16.dp))
    Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
}

/** A Settings row that opens a sub-screen: title, one-line summary, chevron. */
@Composable
private fun NavRow(title: String, summary: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
