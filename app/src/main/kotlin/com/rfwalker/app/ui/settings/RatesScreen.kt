package com.rfwalker.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.ui.MainViewModel
import com.rfwalker.app.ui.capability.LocalFeatureGate
import com.rfwalker.app.ui.screens.sourceName
import com.rfwalker.core.capability.allowedSources
import com.rfwalker.core.source.RateSettings
import com.rfwalker.app.ui.PreCheckRules

private const val STEP_MS = 1_000L

/** "Cellular 2 s · Wi-Fi 1 s": the normal rates, for the Settings row. */
fun ratesSummary(r: RateSettings): String = "Cellular ${r.cellNormalMs / STEP_MS} s · Wi-Fi ${r.linkNormalMs / STEP_MS} s"

/** Settings > Rates & sources (build 23a): link rates, low-power scans, Record screen defaults. */
@Composable
fun RatesScreen(vm: MainViewModel) {
    val r by vm.rateSettings.collectAsStateWithLifecycle()
    val sources by vm.recordSources.collectAsStateWithLifecycle()
    val lowPower by vm.recordLowPower.collectAsStateWithLifecycle()
    val allowed = LocalFeatureGate.current.allowedSources()

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Rates", style = MaterialTheme.typography.titleLarge)
        Text(
            "How often the app asks the phone for a new value. Applies at once to running radios.",
            Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        RateRow("Cellular", r.cellNormalMs, RateSettings.CELL_FLOOR_MS) { vm.setRateSettings(r.copy(cellNormalMs = it)) }
        RateRow("Cellular, low-power", r.cellLowMs, RateSettings.CELL_FLOOR_MS) { vm.setRateSettings(r.copy(cellLowMs = it)) }
        RateRow("Wi-Fi link", r.linkNormalMs, RateSettings.LINK_FLOOR_MS) { vm.setRateSettings(r.copy(linkNormalMs = it)) }
        RateRow("Wi-Fi link, low-power", r.linkLowMs, RateSettings.LINK_FLOOR_MS) { vm.setRateSettings(r.copy(linkLowMs = it)) }
        SwitchRow(
            "Wi-Fi scans in low-power",
            "Off: a low-power recording starts no Wi-Fi scans (scans other apps start are still used).",
            r.lowPowerScans,
        ) { vm.setRateSettings(r.copy(lowPowerScans = it)) }

        HorizontalDivider(Modifier.padding(top = 16.dp))
        Text("Record screen defaults", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
        Text(
            "What the Record screen starts with. Each recording also saves its own choice here.",
            Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val shown = PreCheckRules.RECORDABLE.filter { it in allowed }
        shown.forEach { id ->
            val on = id in sources
            // At least one source stays on: the last one cannot be switched off.
            val lastOn = on && shown.count { it in sources } == 1
            SwitchRow(sourceName(id), null, on, enabled = !lastOn) { v -> vm.setRecordSources(if (v) sources + id else sources - id) }
        }
        SwitchRow("Low-power", "Slower rates while recording, to save battery.", lowPower) { vm.setRecordLowPower(it) }
    }
}

@Composable
private fun RateRow(title: String, ms: Long, floorMs: Long, onSet: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${floorMs / STEP_MS}–${RateSettings.MAX_MS / STEP_MS} s",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Stepper(
            "${ms / STEP_MS} s",
            onMinus = { onSet(ms - STEP_MS) },
            onPlus = { onSet(ms + STEP_MS) },
            minusEnabled = ms > floorMs,
            plusEnabled = ms < RateSettings.MAX_MS,
            valueLabel = title,
        )
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
