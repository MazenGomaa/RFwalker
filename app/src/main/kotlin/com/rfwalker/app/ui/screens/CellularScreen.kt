package com.rfwalker.app.ui.screens

import com.rfwalker.app.settings.LocalThresholds
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.TextButton
import com.rfwalker.core.track.TrackTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextOverflow
import com.rfwalker.core.cellular.SignalExtras
import com.rfwalker.core.source.ReadingBatch
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.permissions.Feature
import com.rfwalker.app.ui.LandOnEdge
import com.rfwalker.app.ui.tabEdgeSwipe
import com.rfwalker.app.ui.CellularInfoViewModel
import com.rfwalker.app.ui.SourcesViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import com.rfwalker.core.cellular.Calibration
import com.rfwalker.core.cellular.CellIds
import com.rfwalker.core.cellular.ChannelLabels
import com.rfwalker.core.cellular.MetricKind
import com.rfwalker.core.cellular.MetricValue
import com.rfwalker.core.cellular.Metrics
import com.rfwalker.core.cellular.Mode
import com.rfwalker.core.cellular.ModeHold
import com.rfwalker.core.cellular.carrierAggregation
import com.rfwalker.core.cellular.PairedReading
import com.rfwalker.core.cellular.Plausibility
import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.cellular.ServiceMenu
import com.rfwalker.core.cellular.TimedSeries
import com.rfwalker.core.cellular.detailsTarget
import com.rfwalker.core.cellular.headline
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.format.Plural
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.SourceStatus
import java.util.Locale


internal fun Quality.label() = when (this) {
    Quality.EXCELLENT -> "Excellent"
    Quality.GOOD -> "Good"
    Quality.FAIR -> "Fair"
    Quality.POOR -> "Poor"
}

internal fun Quality.color() = when (this) {
    Quality.EXCELLENT -> Color(0xFF43A047)
    Quality.GOOD -> Color(0xFF9CCC65)
    Quality.FAIR -> Color(0xFFFFB300)
    Quality.POOR -> Color(0xFFEF5350)
}

private fun MetricKind.title() = when (this) {
    MetricKind.RSRP -> "RSRP"
    MetricKind.RSRQ -> "RSRQ"
    MetricKind.SINR -> "SINR"
    MetricKind.GSM_RSSI -> "RSSI"
    MetricKind.RSCP -> "RSCP"
    MetricKind.ECNO -> "Ec/No"
    MetricKind.NR_RSRP -> "SS-RSRP"
    MetricKind.NR_RSRQ -> "SS-RSRQ"
    MetricKind.NR_SINR -> "SS-SINR"
}

private fun MetricValue.adjusted(offsetDb: Int): MetricValue =
    if (offsetDb != 0 && kind.unit == "dBm") copy(value = value + offsetDb) else this

private fun MetricValue.text() = String.format(Locale.ROOT, "%.0f %s", value, kind.unit)

/** Which extra section of a SIM panel is open. Only one at a time keeps the panel short. */
private enum class Section(val title: String) { NONE(""), DETAILS("Details"), SIM("SIM"), OTHERS("Other cells"), COMPARE("Compare") }

private val CELL_TABS = listOf("SIMs", "Network", "Phone")

@Composable
fun CellularScreen(vm: SourcesViewModel = hiltViewModel()) {
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    Gate(demo, Feature.CELLULAR) { CellularContent(vm, demo) }
}

@Composable
private fun CellularContent(vm: SourcesViewModel, demo: Boolean) {
    val source: RadioSource<SimCellReading> = vm.cellular
    HoldSource(source, "ui.cellular")
    val status by source.status.collectAsStateWithLifecycle()
    val batch by latestBatch(source)
    val history by vm.cellularHistory.points.collectAsStateWithLifecycle()
    val offsets by vm.cellOffsets.collectAsStateWithLifecycle()
    val pairs by vm.calibration.pairs.collectAsStateWithLifecycle()
    val pager = rememberPagerState { CELL_TABS.size }
    LandOnEdge(pager, "cellular")
    val scope = rememberCoroutineScope()
    val info: CellularInfoViewModel = hiltViewModel()
    // Reload SIM / carrier / phone values on the platform's change callbacks while this screen is visible.
    LifecycleStartEffect(demo) {
        val handle = info.watch()
        onStopOrDispose { runCatching { handle.close() } }
    }
    // Mobile network callback and 1 s traffic counters only while the Network sub-view is on screen.
    val onNetwork = pager.currentPage == 1
    LifecycleStartEffect(onNetwork) {
        if (onNetwork) info.startNetwork()
        onStopOrDispose { info.stopNetwork() }
    }
    val sims = batch?.items.orEmpty().sortedBy { it.slotIndex }

    Column(Modifier.padding(horizontal = 12.dp)) {
        StatusBanner(status, "cellular")
        LowPowerBanner(com.rfwalker.core.source.SourceId.CELLULAR)
        // Same look as the Wi-Fi tab row; swipe left and right to change view.
        ScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 0.dp) {
            CELL_TABS.forEachIndexed { i, title ->
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }) {
                    Text(
                        title, Modifier.padding(vertical = 12.dp, horizontal = 4.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                        color = if (pager.currentPage == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize().tabEdgeSwipe(), beyondViewportPageCount = 1, verticalAlignment = Alignment.Top) { page ->
            when (page) {
                0 -> SimsPage(vm, status, batch, history, offsets, pairs)
                1 -> MobileNetworkPage(sims)
                else -> CellularPhonePage(sims)
            }
        }
    }
}

@Composable
private fun SimsPage(
    vm: SourcesViewModel,
    status: SourceStatus,
    batch: ReadingBatch<SimCellReading>?,
    history: Map<Int, List<TimedSeries.Point>>,
    offsets: Map<Int, Int>,
    pairs: Map<Int, List<PairedReading>>,
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (status == SourceStatus.Disabled(DisabledReason.AIRPLANE_MODE)) {
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Open airplane mode settings") }
        }
        val age = ageLabel(batch)
        AgeText(age)
        // Old value (no update for a while) or the source is not running: the big values are greyed out.
        val stale = age != null || status != SourceStatus.Running
        val items = batch?.items.orEmpty().sortedBy { it.slotIndex }
        if (batch != null && items.isEmpty() && status == SourceStatus.Disabled(DisabledReason.NO_SIM)) {
            Text("Insert a physical SIM to see cellular values.", style = MaterialTheme.typography.bodyLarge)
        }
        items.forEach {
            SimPanel(
                it, history[it.subscriptionId].orEmpty(), batch?.elapsedNs ?: 0L,
                offsetDb = offsets[it.slotIndex] ?: 0,
                stale = stale,
                pairs = pairs[it.slotIndex].orEmpty(),
                onAddPair = { p -> vm.calibration.add(it.slotIndex, p) },
                onClearPairs = { vm.calibration.clear(it.slotIndex) },
                onUseOffset = { db -> vm.setCellOffset(it.slotIndex, db) },
            )
        }
    }
}

/**
 * One SIM. The coloured edge on the left is the quality class, so a glance down the screen reads both SIMs.
 * Top: name and badges. Middle: the big value beside its two-minute line. Bottom: three chips that open one section
 * at a time (cell details, other cells, comparison with the service menu).
 */
@Composable
private fun SimPanel(
    sim: SimCellReading,
    points: List<TimedSeries.Point>,
    nowNs: Long,
    offsetDb: Int,
    stale: Boolean,
    pairs: List<PairedReading>,
    onAddPair: (PairedReading) -> Unit,
    onClearPairs: () -> Unit,
    onUseOffset: (Int) -> Unit,
) {
    val qualityTable = LocalThresholds.current.quality()
    val head = sim.headline()
    val details = sim.detailsTarget()
    // "4G+" is held for 5 s so carrier aggregation switching on and off does not make the badge flicker.
    val modeHold = remember(sim.subscriptionId) { ModeHold() }
    val mode = modeHold.apply(Mode.label(sim.cells, sim.displayOverride, sim.carrierAggregation()), nowNs / 1_000_000L)
    // The network's country decides DCS 1800 vs PCS 1900 for GSM channels 512-810 (neighbours report no MCC).
    val networkMcc = sim.cells.firstOrNull { it.isRegistered }?.identity?.mcc ?: sim.simPlmn?.mcc
    val rawPrimary = head?.let { Metrics.primary(it.rat, it.signal) }
    val primary = rawPrimary?.adjusted(offsetDb)
    // A value outside what a real measurement can be gets no class and no colour (see Plausibility).
    val plausible = primary?.let { Plausibility.isPlausible(it) } ?: true
    val quality = primary?.takeIf { plausible }?.let { qualityTable.classify(it) }
    val qColor = quality?.takeIf { !stale }?.color() ?: MaterialTheme.colorScheme.onSurfaceVariant
    val qLabel = (quality?.label() ?: "Not plausible") + if (stale) " · not current" else ""
    var section by rememberSaveable(sim.subscriptionId) { mutableStateOf(Section.NONE) }
    val others = sim.cells.filter { it.identity != head?.identity }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier.width(5.dp).fillMaxHeight()
                    .background(if (quality != null && !stale) qColor else MaterialTheme.colorScheme.outlineVariant),
            )
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // A long carrier name ends in "…" instead of pushing the badges off the card.
                    Text(
                        "SIM ${sim.slotIndex + 1} · ${sim.carrier ?: MISSING}", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (sim.isDataSim) Badge("DATA")
                        Badge(mode?.text ?: MISSING)
                    }
                }
                ServiceLine(sim)

                if (head == null || primary == null) {
                    Text(MISSING, style = MaterialTheme.typography.displaySmall)
                    Text(
                        if (head == null) "No registered cell reported" else "No signal value reported for ${head.rat}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().alpha(if (stale) 0.45f else 1f),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                buildAnnotatedString {
                                    withStyle(SpanStyle(fontSize = 44.sp)) { append(String.format(Locale.ROOT, "%.0f", primary.value)) }
                                    withStyle(SpanStyle(fontSize = 16.sp)) { append(" ${primary.kind.unit}") }
                                },
                                style = MaterialTheme.typography.displayMedium, color = qColor,
                            )
                            Text(
                                "${if (head.rat == Rat.UMTS) "WCDMA" else head.rat.name} ${primary.kind.title()} · $qLabel",
                                style = MaterialTheme.typography.labelLarge, color = qColor,
                            )
                            if (offsetDb != 0 && rawPrimary != null) {
                                Text(
                                    String.format(Locale.ROOT, "Adjusted %+d dB, raw %s", offsetDb, rawPrimary.text()),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                        }
                        // Fixed width: half the card made "WCDMA RSCP · Excellent" wrap.
                        Sparkline(points.map { it.copy(value = it.value + offsetDb) }, nowNs, qColor, Modifier.width(112.dp))
                    }
                    ChannelLine(head.identity, networkMcc)
                    val secondary = Metrics.secondary(head.rat, head.signal)
                    if (secondary.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            secondary.forEach { m ->
                                val sc = if (Plausibility.isPlausible(m)) qualityTable.classify(m).color() else MaterialTheme.colorScheme.onSurfaceVariant
                                Text(
                                    buildAnnotatedString {
                                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append("${m.kind.title()} ") }
                                        withStyle(SpanStyle(color = sc)) { append(m.text()) }
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }

                // Wraps to a second line instead of clipping "Compare" at the card edge.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Section.DETAILS to (details != null),
                        Section.SIM to true,
                        Section.OTHERS to others.isNotEmpty(),
                        Section.COMPARE to (rawPrimary != null),
                    ).filter { it.second }.forEach { (s, _) ->
                        val label = if (s == Section.OTHERS) "${s.title} (${others.size})" else s.title
                        FilterChip(
                            selected = section == s,
                            onClick = { section = if (section == s) Section.NONE else s },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                when (section) {
                    Section.DETAILS -> details?.let {
                        if (it.isLteAnchor) {
                            Text(
                                "LTE anchor (the 5G NSA leg gives no cell identity)",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ChannelLine(it.identity, networkMcc)
                        }
                        if (TrackTarget.Cell.canTrack(it.identity)) {
                            val onTrack = LocalOpenTrack.current
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { onTrack(TrackTarget.Cell.of(sim.slotIndex + 1, it.identity)) }) { Text("Track") }
                            }
                        }
                        IdentityRows(it.identity)
                        CellExtrasSection(sim, it.identity)
                    }
                    Section.SIM -> SimInfoSection(sim)
                    Section.OTHERS -> OtherCells(others, offsetDb, head?.identity, sim.subscriptionId, networkMcc, sim.slotIndex + 1)
                    Section.COMPARE -> if (rawPrimary != null && head != null) {
                        CompareHelper(head.rat.name, rawPrimary, pairs, offsetDb, onAddPair, onClearPairs, onUseOffset)
                    }
                    Section.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 1.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** Only says something when there is something to say: no service, roaming, or a different registered network. */
@Composable
private fun ServiceLine(sim: SimCellReading) {
    val sv = sim.service
    val text = when {
        sv == null -> "Waiting for service state…"
        !sv.inService -> "No service"
        else -> listOfNotNull(
            sv.operatorName?.takeIf { !it.equals(sim.carrier, ignoreCase = true) }?.let { "Registered on $it" },
            "Roaming".takeIf { sv.roaming },
        ).joinToString(", ").ifEmpty { null }
    } ?: return
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ChannelLine(id: CellIdentity?, networkMcc: String?) {
    val text = if (id == null) {
        // 5G NSA: the NR leg shows up only in SignalStrength, so the platform gives no band, channel or cell identity.
        "NR leg from signal strength: band and channel not reported"
    } else {
        val s = ChannelLabels.summarize(id, networkMcc)
        "${s.bandLabel ?: MISSING}  ${s.channelName} ${s.channel ?: MISSING}  ${s.dlMhz.label()}"
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun IdentityRows(id: CellIdentity) {
    val rows = mutableListOf<Pair<String, String>>()
    fun v(x: Any?) = x?.toString() ?: MISSING
    when (id.rat) {
        Rat.LTE -> {
            rows += "Cell ID" to v(id.cellId)
            id.cellId?.let { CellIds.lte(it.toInt()).let { c -> rows += "eNB / sector" to "${c.enb} / ${c.sector}" } }
            rows += "PCI" to v(id.pci)
            rows += "TAC" to v(id.areaCode)
            rows += "Bandwidth" to (id.bandwidthKhz?.let { "${it / 1000.0} MHz" } ?: MISSING)
        }
        Rat.NR -> {
            rows += "NCI" to v(id.cellId)
            id.cellId?.let { CellIds.nr(it).let { c -> rows += "gNB / cell (24-bit gNB ID)" to "${c.gnb} / ${c.cell}" } }
            rows += "PCI" to v(id.pci)
            rows += "TAC" to v(id.areaCode)
        }
        Rat.UMTS -> {
            rows += "Cell ID" to v(id.cellId)
            rows += "PSC" to v(id.pci)
            rows += "LAC" to v(id.areaCode)
        }
        Rat.GSM -> {
            rows += "Cell ID" to v(id.cellId)
            rows += "BSIC" to v(id.bsic)
            rows += "LAC" to v(id.areaCode)
        }
    }
    rows.forEach { (k, value) -> ValueRow(k, value) }
}

/** Two-minute line of the primary metric. The scale follows the data (at least 10 dB tall); min and max are printed. */
@Composable
private fun Sparkline(points: List<TimedSeries.Point>, nowNs: Long, color: Color, modifier: Modifier = Modifier) {
    val axis = MaterialTheme.colorScheme.outlineVariant
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(52.dp)) {
            drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
            if (points.size < 2) return@Canvas
            val windowNs = 120_000_000_000.0
            val lo0 = points.minOf { it.value }
            val hi0 = points.maxOf { it.value }
            val mid = (lo0 + hi0) / 2
            val half = maxOf((hi0 - lo0) / 2 + 2, 5.0)
            val lo = mid - half
            val span = half * 2
            val path = Path()
            points.forEachIndexed { i, p ->
                val x = (size.width * (1.0 - (nowNs - p.tNs) / windowNs)).toFloat().coerceIn(0f, size.width)
                val y = (size.height * (1.0 - (p.value - lo) / span)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 3f))
        }
        val lo = points.minOfOrNull { it.value }
        val hi = points.maxOfOrNull { it.value }
        Text(
            if (lo == null || hi == null) "2 min: collecting…" else String.format(Locale.ROOT, "2 min: %.0f to %.0f", lo, hi),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Gsm cells at the reported floor (-113 dBm) carry no usable signal; they are collapsed under one line, not dropped. */
private fun isFloorGsm(c: CellObservation) = c.identity.rat == Rat.GSM && c.signal.rssiDbm?.value == -113

/** A neighbor WCDMA cell whose RSCP is outside the plausible range (the S24 sends -24 dBm with Ec/No 0 as a placeholder). */
private fun isPlaceholderUmts(c: CellObservation) =
    c.identity.rat == Rat.UMTS && !c.isRegistered &&
        Metrics.primary(c.identity.rat, c.signal)?.let { !Plausibility.isPlausible(it) } == true

@Composable
private fun OtherCells(others: List<CellObservation>, offsetDb: Int, serving: CellIdentity?, subId: Int, networkMcc: String?, simNumber: Int) {
    if (others.isEmpty()) {
        Text("No other cells in the latest report. The modem lists them only when it measures them.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val onTrack = LocalOpenTrack.current
    val row: @Composable (CellObservation) -> Unit = { NeighborRow(it, offsetDb, serving, networkMcc) { onTrack(TrackTarget.Cell.of(simNumber, it)) } }
    val floor = others.filter { isFloorGsm(it) }
    val placeholder = others.filter { isPlaceholderUmts(it) }
    val shown = others.filterNot { isFloorGsm(it) || isPlaceholderUmts(it) }
        .sortedWith(
            compareByDescending<CellObservation> { it.isRegistered }
                .thenByDescending { c ->
                    Metrics.primary(c.identity.rat, c.signal)?.takeIf { Plausibility.isPlausible(it) }?.value ?: Double.NEGATIVE_INFINITY
                },
        )
    shown.forEach { row(it) }
    if (floor.isNotEmpty()) {
        var showFloor by rememberSaveable(subId, "floor") { mutableStateOf(false) }
        CollapseToggle(
            showFloor, "${floor.size} more 2G cells at -113 dBm, no identity (the lowest value the platform reports)",
        ) { showFloor = !showFloor }
        if (showFloor) floor.forEach { row(it) }
    }
    if (placeholder.isNotEmpty()) {
        var showPlaceholder by rememberSaveable(subId, "placeholder") { mutableStateOf(false) }
        CollapseToggle(
            showPlaceholder, Plural.of(placeholder.size, "placeholder 3G cell") + " hidden (no real measurement)",
        ) { showPlaceholder = !showPlaceholder }
        if (showPlaceholder) placeholder.forEach { row(it) }
    }
}

/** An outlined button (same look as the Details / Other cells chips) so a collapsed group reads as tappable. */
@Composable
private fun CollapseToggle(open: Boolean, text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, Modifier.fillMaxWidth()) {
        Text(
            (if (open) "▼ Hide: " else "▶ Show: ") + text,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun NeighborRow(c: CellObservation, offsetDb: Int, serving: CellIdentity?, networkMcc: String?, onTrack: () -> Unit) {
    val qualityTable = LocalThresholds.current.quality()
    // Tap a row to Track that cell; a cell without PCI/PSC or cell ID could not be found again, so it has no Track.
    val trackable = TrackTarget.Cell.canTrack(c.identity)
    val s = ChannelLabels.summarize(c.identity, networkMcc)
    val m = Metrics.primary(c.identity.rat, c.signal)?.adjusted(offsetDb)
    // Same PCI on the same channel as the main cell is almost certainly that cell measured again.
    val repeatOfServing = serving != null && c.identity.rat == serving.rat && c.identity.pci != null &&
        c.identity.pci == serving.pci && c.identity.channel == serving.channel
    Column(Modifier.fillMaxWidth().then(if (trackable) Modifier.clickable(onClick = onTrack) else Modifier).padding(vertical = 1.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                listOfNotNull(
                    c.identity.rat.name,
                    s.bandLabel ?: MISSING,
                    "${s.channelName} ${s.channel ?: MISSING}",
                    "PCI ${c.identity.pci ?: MISSING}".takeIf { c.identity.rat != Rat.GSM },
                    "serving".takeIf { c.isRegistered && c.connectionStatus != SignalExtras.CONNECTION_SECONDARY },
                    "secondary serving (CA)".takeIf { c.connectionStatus == SignalExtras.CONNECTION_SECONDARY },
                    "same PCI and channel as the main cell".takeIf { repeatOfServing },
                ).joinToString("  "),
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall,
            )
            if (m == null) {
                Text(MISSING, style = MaterialTheme.typography.bodySmall)
            } else if (!Plausibility.isPlausible(m)) {
                Text("${m.text()} not plausible", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val q = qualityTable.classify(m)
                Text("${m.text()} ${q.label()}", style = MaterialTheme.typography.bodySmall, color = q.color())
            }
        }
        val secondary = Metrics.secondary(c.identity.rat, c.signal).firstOrNull()?.let { "${it.kind.title()} ${it.text()}" }
        if (secondary != null || trackable) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(secondary ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (trackable) Text("Track ›", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/**
 * Compare with the Samsung service menu: type the RSRP it shows (digits only, the minus is added for you, because
 * every dBm value here is negative and many keyboards have no minus key on the number pad), and the app stores it next
 * to the raw value it shows at that moment. The mean difference over several readings smooths the +-4 dB jitter.
 * The big value stays raw until the owner presses "Use as offset".
 */
@Composable
private fun CompareHelper(
    ratName: String,
    raw: MetricValue,
    pairs: List<PairedReading>,
    currentOffsetDb: Int,
    onAdd: (PairedReading) -> Unit,
    onClear: () -> Unit,
    onUseOffset: (Int) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val menuCode = remember { ServiceMenu.codeFor(Build.MANUFACTURER) }
    if (menuCode != null) {
        OutlinedButton(onClick = {
            // ACTION_DIAL only fills the dialer (no permission needed); Samsung's dialer runs secret codes itself.
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_DIAL, Uri.parse(ServiceMenu.dialUri(menuCode))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }) { Text("Open service menu ($menuCode)") }
        Text(
            "The dialer opens with the code typed except the last #: tap # to open the menu. Then use split-screen so both stay live.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Text(
        "App now, raw: $ratName ${raw.kind.title()} ${raw.text()}. Type the matching service menu value without the minus sign, then press Add.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it.filter { c -> c.isDigit() }.take(3) },
            label = { Text("Service menu, dBm") },
            prefix = { Text("−") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        val typedInt = typed.toIntOrNull()
        Button(enabled = typedInt != null, onClick = {
            onAdd(PairedReading(raw.value.toInt(), -typedInt!!))
            typed = ""
        }) { Text("Add") }
    }
    val summary = Calibration.summarize(pairs)
    if (summary == null) {
        Text("No readings yet.", style = MaterialTheme.typography.bodySmall)
    } else {
        pairs.takeLast(5).forEach {
            ValueRow("App ${it.appDbm}, menu ${it.serviceMenuDbm}", String.format(Locale.ROOT, "%+d dB", it.diffDb))
        }
        ValueRow("Readings", summary.count.toString())
        ValueRow("Mean difference (menu − app)", String.format(Locale.ROOT, "%+.1f dB (σ %.1f)", summary.meanDiffDb, summary.stdDevDb))
        ValueRow("Suggested offset", String.format(Locale.ROOT, "%+d dB (now %+d dB)", summary.suggestedOffsetDb, currentOffsetDb))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onUseOffset(summary.suggestedOffsetDb) }) { Text("Use as offset") }
            OutlinedButton(onClick = onClear) { Text("Clear") }
            if (currentOffsetDb != 0) OutlinedButton(onClick = { onUseOffset(0) }) { Text("Offset off") }
        }
    }
}
