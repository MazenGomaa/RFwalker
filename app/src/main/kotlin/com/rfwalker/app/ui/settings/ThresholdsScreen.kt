package com.rfwalker.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.ui.MainViewModel
import com.rfwalker.app.ui.screens.color
import com.rfwalker.app.ui.screens.label
import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.quality.Cut
import com.rfwalker.core.quality.RangeLabels
import com.rfwalker.core.quality.ThresholdGroup
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.quality.thresholdText

private fun ThresholdGroup.header() = when (this) {
    ThresholdGroup.CELLULAR -> "Cellular (4G · 3G · 2G)"
    ThresholdGroup.CELLULAR_5G -> "Cellular 5G"
    ThresholdGroup.WIFI -> "Wi-Fi"
    ThresholdGroup.BLUETOOTH -> "Bluetooth"
    ThresholdGroup.GNSS -> "GNSS"
}

private fun Cut.rowTitle() = when (this) {
    Cut.EXCELLENT -> "Excellent from"
    Cut.GOOD -> "Good from"
    Cut.FAIR -> "Fair from"
}

/**
 * Settings > Quality thresholds (build 23a). One card per [ThresholdKey]; each change is saved at once and every screen
 * re-colours. Stored readings never change. "Reset all" is in the top-bar menu (AppRoot).
 */
@Composable
fun ThresholdsScreen(vm: MainViewModel) {
    val set by vm.thresholds.collectAsStateWithLifecycle()
    LazyColumn(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                "Where each quality word starts. Colours, quality words, session flags and ranking follow these; " +
                    "stored readings never change.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ThresholdGroup.entries.forEach { g ->
            item(key = g.name) {
                Text(g.header(), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
            }
            items(ThresholdKey.entries.filter { it.group == g }, key = { it.name }) { k ->
                ThresholdCard(k, set, vm::setThresholds)
            }
        }
    }
}

@Composable
private fun ThresholdCard(k: ThresholdKey, set: ThresholdSet, onSet: (ThresholdSet) -> Unit) {
    val t = set[k]
    val edited = k in set.edited()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${k.title} (${k.unit})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (edited) {
                    Text(
                        "Edited",
                        Modifier.clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    TextButton(onClick = { onSet(set.reset(k)) }) { Text("Reset") }
                }
            }
            if (k == ThresholdKey.GNSS_CN0) {
                Text(
                    "Mean C/N0 of the 4 strongest satellites.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Cut.entries.forEach { cut ->
                val value = when (cut) { Cut.EXCELLENT -> t.excellent; Cut.GOOD -> t.good; Cut.FAIR -> t.fair }
                val minus = set.step(k, cut, -1)
                val plus = set.step(k, cut, +1)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(cut.rowTitle(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Stepper(
                        thresholdText(value),
                        onMinus = { minus?.let(onSet) },
                        onPlus = { plus?.let(onSet) },
                        minusEnabled = minus != null,
                        plusEnabled = plus != null,
                        valueLabel = "${k.title} ${cut.rowTitle()}",
                    )
                }
            }
            PreviewBar(RangeLabels.of(t, k.unit))
        }
    }
}

/** Four equal coloured parts, Excellent → Poor, each labelled with its range. */
@Composable
private fun PreviewBar(ranges: Map<Quality, String>) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(4.dp))) {
        Quality.entries.forEach { q ->
            Column(Modifier.weight(1f).background(q.color()).padding(vertical = 4.dp)) {
                Text(
                    q.label(), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, color = Color.Black,
                )
                Text(
                    ranges.getValue(q), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, color = Color.Black,
                )
            }
        }
    }
}
