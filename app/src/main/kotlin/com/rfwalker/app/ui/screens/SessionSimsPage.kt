package com.rfwalker.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rfwalker.app.data.SessionDetail
import com.rfwalker.app.data.TargetSummary
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.survey.NO_SERVICE_KEY
import com.rfwalker.core.survey.SimVersusResult
import com.rfwalker.core.survey.TargetKey
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** SIMs page: SIM1 and SIM2 side by side, then which SIM was better at the same moments. */
@Composable
internal fun SessionSimsPage(d: SessionDetail) {
    val sim1 = d.targets.firstOrNull { it.key == TargetKey.CellSim(1) }
    val sim2 = d.targets.firstOrNull { it.key == TargetKey.CellSim(2) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (sim1 == null && sim2 == null) {
            Text("No cellular values in this session.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SimRow("", targetTitle(TargetKey.CellSim(1), d.session), targetTitle(TargetKey.CellSim(2), d.session), header = true)
                SimRow("RAT share", sim1?.let(::shareText), sim2?.let(::shareText))
                SimRow("Primary median", sim1?.let(::primaryText), sim2?.let(::primaryText))
                SimRow("p10", sim1?.primary?.let { valueText(it.p10, it.unit) }, sim2?.primary?.let { valueText(it.p10, it.unit) })
                SimRow("Secondary", sim1?.let(::secondaryText), sim2?.let(::secondaryText))
                SimRow("No service", sim1?.let(::noServiceText), sim2?.let(::noServiceText))
                SimRow("Handovers", sim1?.cellular?.handovers?.toString(), sim2?.cellular?.handovers?.toString())
            }
        }
        when {
            sim1 == null || sim2 == null -> Text("Only one SIM in this session.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            d.simVersus == null -> Text("The SIMs were never measured within 2 s of each other.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> VersusCard(d.simVersus)
        }
    }
}

@Composable
private fun SimRow(label: String, a: String?, b: String?, header: Boolean = false) {
    val style = if (header) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(0.9f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(a ?: MISSING, Modifier.weight(1f), style = style, color = if (header) SIM1_COLOR else MaterialTheme.colorScheme.onSurface)
        Text(b ?: MISSING, Modifier.weight(1f), style = style, color = if (header) SIM2_COLOR else MaterialTheme.colorScheme.onSurface)
    }
}

private fun shareText(t: TargetSummary): String? = t.cellular?.ratSharePct?.entries?.sortedByDescending { it.value }
    ?.joinToString("\n") { (k, v) -> "${if (k == NO_SERVICE_KEY) "none" else k} ${v.roundToInt()}%" }?.ifEmpty { null }

private fun primaryText(t: TargetSummary): String? = t.primary?.let { "${valueText(it.median, it.unit)}\n${metricLabel(it.metric)}" }

private fun secondaryText(t: TargetSummary): String? = t.secondary?.let { "${valueText(it.median, it.unit)}\n${metricLabel(it.metric)}" }

/** "4% (12 s)": samples are one per second. */
private fun noServiceText(t: TargetSummary): String? = t.cellular?.let { c ->
    val s = (c.samples * c.noServicePct / 100).roundToLong()
    "${c.noServicePct.roundToInt()}% ($s s)"
}

@Composable
private fun VersusCard(v: SimVersusResult) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Better of the two", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(4.dp))) {
                val tie = MaterialTheme.colorScheme.outlineVariant
                listOf(v.sim1BetterPct to SIM1_COLOR, v.tiePct to tie, v.sim2BetterPct to SIM2_COLOR).forEach { (pct, c) ->
                    if (pct > 0) Box(Modifier.weight(pct.toFloat()).fillMaxHeight().background(c))
                }
            }
            Row {
                Text("SIM 1 ${v.sim1BetterPct.roundToInt()}%", Modifier.weight(1f), color = SIM1_COLOR)
                Text("tie ${v.tiePct.roundToInt()}%", Modifier.weight(1f), textAlign = TextAlign.Center)
                Text("SIM 2 ${v.sim2BetterPct.roundToInt()}%", Modifier.weight(1f), textAlign = TextAlign.End, color = SIM2_COLOR)
            }
            Text(
                "${v.pairs} pairs within 2 s. Better = higher technology (5G/4G > 3G > 2G), else more than 1 dB stronger.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
