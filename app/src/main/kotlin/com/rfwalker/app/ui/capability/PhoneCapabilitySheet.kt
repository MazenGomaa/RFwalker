package com.rfwalker.app.ui.capability

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.rfwalker.core.capability.Area
import com.rfwalker.core.capability.CapabilitySummary
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.FeatureGate
import com.rfwalker.core.capability.FeatureKind
import com.rfwalker.core.capability.FeatureState
import com.rfwalker.core.capability.FeatureText
import com.rfwalker.core.capability.ProbeAnswers
import kotlinx.coroutines.launch

/** The lazy list's items, flat, so the strip can scroll to an area heading by index. */
private sealed interface SheetItem {
    data object Header : SheetItem
    data object Strip : SheetItem
    data object Checking : SheetItem
    data class Heading(val area: Area) : SheetItem
    data class Row(val feature: Feature) : SheetItem
    data class TabMissing(val area: Area, val tab: Feature) : SheetItem
    data class Unknown(val area: Area) : SheetItem
}

/**
 * What this phone has, per radio (design 2026-12-03 section 4.1): header, signal-bar strip, then every [Feature]
 * grouped by [Area] with a state glyph; tapping a row shows its plain meaning and the raw evidence. Used by the first
 * run and by Settings > Phone capabilities, which adds its per-row control through [rowTrailing].
 */
@Composable
fun PhoneCapabilitySheet(
    model: String,
    sdkInt: Int,
    progress: CheckProgress,
    unknownActions: @Composable (Area) -> Unit,
    modifier: Modifier = Modifier,
    rowTrailing: @Composable (Feature) -> Unit = {},
    banner: @Composable () -> Unit = {},
    /** Settings: a missing tab still gets its own row, so it can be forced on. */
    withTabRow: Boolean = false,
) {
    val gate = progress.gate
    val answers = progress.report?.answers.orEmpty()
    val summaries = CapabilitySummary.of(gate?.decisions, progress.done)
    val items = sheetItems(gate, withTabRow)
    val carried = CapabilitySummary.carried(gate?.decisions, progress.report?.carriedFromMs.orEmpty())
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LazyColumn(modifier, state = listState) {
        items(items.size, key = { items[it].toString() }) { i ->
            when (val item = items[i]) {
                SheetItem.Header -> Column(Modifier.padding(bottom = 16.dp)) {
                    Text(model, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Android ${Build.VERSION.RELEASE} (API $sdkInt)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SheetItem.Strip -> Column {
                    CapabilityStrip(summaries) { area ->
                        val target = items.indexOf(SheetItem.Heading(area))
                        if (target >= 0) scope.launch { listState.animateScrollToItem(target) }
                    }
                    banner()
                    HorizontalDivider(Modifier.padding(top = 10.dp))
                    Text(
                        "Tap a feature to see what Android reported.",
                        Modifier.padding(top = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SheetItem.Checking -> Text(
                    "Checking…",
                    Modifier.padding(vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is SheetItem.Heading -> Row(
                    Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(item.area.title, style = MaterialTheme.typography.titleMedium)
                    if (item.area == Area.GNSS) FeatureText.gnssChip(answers)?.let {
                        Text(
                            it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                is SheetItem.Row -> FeatureRow(item.feature, gate!!, answers, carried[item.feature], rowTrailing)
                is SheetItem.TabMissing -> Text(
                    "No ${item.area.title} on this phone." +
                        if (gate?.isOn(item.tab) == true) "" else " The ${item.area.title} tab is hidden.",
                    Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
                is SheetItem.Unknown -> Column(Modifier.padding(start = 36.dp, top = 4.dp, bottom = 4.dp)) {
                    unknownActions(item.area)
                }
            }
        }
    }
}

private fun sheetItems(gate: FeatureGate?, withTabRow: Boolean): List<SheetItem> = buildList {
    add(SheetItem.Header)
    add(SheetItem.Strip)
    if (gate == null) {
        add(SheetItem.Checking)
        return@buildList
    }
    Area.entries.forEach { area ->
        add(SheetItem.Heading(area))
        val features = Feature.entries.filter { it.area == area }
        val tab = features.firstOrNull { it.kind == FeatureKind.TAB }
        if (tab != null && gate.decisions[tab]?.supported == false) {
            add(SheetItem.TabMissing(area, tab))
            // Settings needs the tab's own row for its override (force the tab on).
            if (withTabRow) add(SheetItem.Row(tab))
        } else {
            features.forEach { add(SheetItem.Row(it)) }
            if (features.any { gate.decisions[it]?.supported == null }) add(SheetItem.Unknown(area))
        }
    }
}

/** The line under a feature's title; second = the feature is off. Null when it simply follows a passed check. */
private fun stateNote(f: Feature, s: FeatureState): Pair<String, Boolean>? = when (s) {
    FeatureState.CUT -> "hidden in the app" to true
    FeatureState.FORCED_OFF -> "turned off by you" to true
    FeatureState.FORCED_ON -> "forced on by you" to false
    FeatureState.NEEDS_PARENT -> "off: needs ${f.parent?.let { FeatureText.title(it) }}" to true
    FeatureState.ON, FeatureState.NOT_CHECKED -> null
}

@Composable
private fun FeatureRow(
    f: Feature,
    gate: FeatureGate,
    answers: ProbeAnswers,
    /** Wall-clock ms of the earlier check this row's answer was kept from (F22-4); null = measured by the last check. */
    carriedFromMs: Long?,
    trailing: @Composable (Feature) -> Unit,
) {
    var open by rememberSaveable(f.id) { mutableStateOf(false) }
    val chevron by animateFloatAsState(if (open) 180f else 0f, label = "chevron-${f.id}")
    val supported = gate.decisions[f]?.supported
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = if (open) "Hide details" else "Show details") { open = !open }
            .padding(vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (supported) {
                true -> Icon(Icons.Filled.CheckCircle, "Supported", tint = colors.primary)
                false -> Icon(Icons.Filled.Cancel, "Not on this phone", tint = colors.error)
                null -> Icon(Icons.AutoMirrored.Outlined.HelpOutline, "Can't tell yet", tint = colors.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(FeatureText.title(f), style = MaterialTheme.typography.bodyLarge)
                if (f.kind != FeatureKind.INFO) stateNote(f, gate.state(f))?.let { (text, isOff) ->
                    Text(text, style = MaterialTheme.typography.bodySmall, color = if (isOff) colors.error else colors.primary)
                }
                carriedFromMs?.let {
                    Text(
                        "from the check of ${checkTimeLabel(it)}",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
            }
            FeatureText.value(f, answers)?.let {
                Text(
                    it, Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
            trailing(f)
            Icon(Icons.Filled.ExpandMore, null, Modifier.padding(start = 4.dp).rotate(chevron), tint = colors.onSurfaceVariant)
        }
        if (open) {
            Column(Modifier.padding(start = 36.dp, top = 6.dp)) {
                Text(FeatureText.meaning(f), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Text(gate.why(f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                carriedFromMs?.let {
                    Text(
                        "Bluetooth was off at the last check, so this answer is kept from the check of " +
                            "${checkTimeLabel(it)}. Turn Bluetooth on and run the check again to measure it now.",
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
