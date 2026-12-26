package com.rfwalker.app.ui.screens

import com.rfwalker.app.settings.LocalThresholds
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.data.CompareTable
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.TargetSummary
import com.rfwalker.app.ui.CompareViewModel
import com.rfwalker.app.ui.RankedRow
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.Rat
import com.rfwalker.core.survey.NO_SERVICE_KEY
import com.rfwalker.core.survey.Ranked
import com.rfwalker.core.survey.TargetKey

private val NAME_W = 112.dp
private val MAX_CELL_W = 108.dp
private val MIN_CELL_W = 84.dp
private val START_PAD = 16.dp

/**
 * Column width: the columns share the width beside the names (at most [MAX_CELL_W]); only when that would be under
 * [MIN_CELL_W] do they keep [MIN_CELL_W] and scroll sideways (S24 2026-11-16: three 108 dp columns cut Wi-Fi off).
 */
private fun cellWidth(available: Dp, columns: Int): Dp {
    if (columns <= 0) return MAX_CELL_W
    val share = (available - START_PAD - NAME_W) / columns
    return share.coerceIn(MIN_CELL_W, MAX_CELL_W)
}

/** Compare (route `compare/{ids}`): one row per session, one column per target, rank per column. */
@Composable
fun CompareScreen(vm: CompareViewModel = hiltViewModel()) {
    val table by vm.table.collectAsStateWithLifecycle()
    val column by vm.column.collectAsStateWithLifecycle()
    val ranked by vm.ranked.collectAsStateWithLifecycle()
    val t = table
    if (t == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val hScroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val cellW = cellWidth(maxWidth, t.columns.size)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (t.columns.isEmpty()) item {
            Text("None of these sessions has statistics.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@item
        }
        item {
            Text(
                "Tap a column for its ranking. Rank: technology first (5G/4G > 3G > 2G), then median; within 1 dB the " +
                    "secondary value, then p10. n < 3 is not ranked.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { HeaderRow(t, column, hScroll, cellW, onSelect = vm::selectColumn) }
        items(t.sessions, key = { it.id }) { s -> SessionCompareRow(s, t, column, hScroll, cellW) }
        column?.let { key ->
            item {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    "Ranking: ${columnTitle(key)}", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(ranked, key = { "r" + it.session.id }) { RankedCard(it) }
        }
    }
    }
}

internal fun columnTitle(key: TargetKey): String = when (key) {
    is TargetKey.CellSim -> "SIM ${key.simNumber}"
    TargetKey.WifiConnected -> "Wi-Fi"
    is TargetKey.WifiSsid -> "“${key.ssid}”"
    is TargetKey.Ble -> "BT ${key.address.takeLast(5)}"
    TargetKey.Gnss -> "GNSS"
}

/** Most common in-service RAT ("4G"), or null for non-cellular targets. */
private fun ratBadge(t: TargetSummary): String? = t.cellular?.ratSharePct
    ?.filterKeys { it != NO_SERVICE_KEY }?.maxByOrNull { it.value }?.key
    ?.let { k -> Rat.entries.firstOrNull { it.name == k } }?.let(::ratName)

@Composable
private fun HeaderRow(t: CompareTable, selected: TargetKey?, h: ScrollState, cellW: Dp, onSelect: (TargetKey) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = START_PAD), verticalAlignment = Alignment.CenterVertically) {
        Text("Session", Modifier.width(NAME_W), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(h)) {
            t.columns.forEach { key ->
                val on = key == selected
                Text(
                    columnTitle(key),
                    Modifier.width(cellW).clickable { onSelect(key) }
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun SessionCompareRow(s: SessionEntity, t: CompareTable, selected: TargetKey?, h: ScrollState, cellW: Dp) {
    Row(Modifier.fillMaxWidth().padding(start = START_PAD).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(NAME_W).padding(end = 6.dp)) {
            Text(s.name.removePrefix("Demo · "), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(kindLabel(s.kind), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.horizontalScroll(h)) {
            t.columns.forEach { key ->
                val rank = t.ranks[key]?.firstOrNull { it.sessionId == s.id }
                CompareCell(t.cells[s.id to key], rank, highlight = key == selected, cellW)
            }
        }
    }
}

@Composable
private fun CompareCell(cell: TargetSummary?, rank: Ranked?, highlight: Boolean, cellW: Dp) {
    val bg = if (highlight) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface
    Column(Modifier.width(cellW).height(64.dp).background(bg).padding(horizontal = 6.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center) {
        val p = cell?.primary
        if (cell == null || p?.median == null) {
            Text(MISSING, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        Text(valueText(p.median, ""), style = MaterialTheme.typography.titleMedium, color = primaryColor(cell, LocalThresholds.current) ?: MaterialTheme.colorScheme.onSurface)
        val badge = ratBadge(cell)
        val rankText = when {
            rank?.insufficient == true || p.n < 3 -> "n<3"
            rank?.rank != null -> "#${rank.rank}"
            else -> ""
        }
        Text(
            listOfNotNull(badge, rankText.ifEmpty { null }).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (rank?.rank == 1) FontWeight.Bold else FontWeight.Normal,
            color = if (rank?.rank == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RankedCard(r: RankedRow) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        r.rank != null -> "#${r.rank}"
                        r.insufficient -> "n<3"
                        else -> MISSING
                    },
                    Modifier.width(44.dp), style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (r.rank == 1) FontWeight.Bold else FontWeight.Normal,
                )
                Text(r.session.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val p = r.cell?.primary
            if (p == null) {
                Text("Not in this session", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    "median ${valueText(p.median, p.unit)} · p10 ${valueText(p.p10, "")} · p90 ${valueText(p.p90, "")} · n ${p.n}" +
                        (r.cell.secondary?.let { " · ${metricLabel(it.metric)} ${valueText(it.median, it.unit)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
