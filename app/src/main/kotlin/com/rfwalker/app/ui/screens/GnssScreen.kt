package com.rfwalker.app.ui.screens

import com.rfwalker.app.settings.LocalThresholds
import com.rfwalker.core.quality.ThresholdKey
import androidx.compose.material3.TextButton
import com.rfwalker.core.track.TrackTarget
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.permissions.Feature
import com.rfwalker.app.ui.capability.LocalFeatureGate
import com.rfwalker.app.ui.capability.NotSupported
import com.rfwalker.core.capability.Feature as Cap
import com.rfwalker.app.ui.LandOnEdge
import com.rfwalker.app.ui.ListTouch
import com.rfwalker.app.ui.tabEdgeSwipe
import com.rfwalker.app.ui.trackTouch
import com.rfwalker.app.ui.GnssViewModel
import com.rfwalker.app.ui.SourcesViewModel
import com.rfwalker.app.ui.theme.Plex
import com.rfwalker.core.format.HeldOrder
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.format.Plural
import com.rfwalker.core.gnss.Box as LabelBox
import com.rfwalker.core.gnss.ConstellationBars
import com.rfwalker.core.gnss.GnssBand
import com.rfwalker.core.gnss.GnssBands
import com.rfwalker.core.gnss.GnssChartLayout
import com.rfwalker.core.gnss.GnssQuality
import com.rfwalker.core.gnss.GnssSummary
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssEngineInfo
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.SourceStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Empty text for the satellite tabs. */
private const val NO_SATS = "No satellites yet. The first ones can take up to a minute; indoors, try near a window."

private val GNSS_TABS = listOf("Bars", "Sky", "Satellites", "Fix", "Measurements", "Messages", "Phone")
private const val PAGE_FIX = 3
private const val PAGE_MEASUREMENTS = 4
private const val PAGE_MESSAGES = 5
private const val PAGE_PHONE = 6

private fun satKey(s: GnssSatReading) = "${s.constellation}-${s.svid}-${s.carrierFreqHz}"

/** Bar chart top: C/N0 above this is drawn at full height. */
private const val CHART_MAX_DBHZ = 50.0

/** Second-frequency signals (L5 / E5a / B2a) are drawn in a lighter tint of the constellation colour. */
private const val L5_ALPHA = 0.5f

internal fun constellationColor(c: Constellation): Color = when (c) {
    Constellation.GPS -> Color(0xFF1E88E5)
    Constellation.GLONASS -> Color(0xFFE53935)
    Constellation.GALILEO -> Color(0xFF8E24AA)
    Constellation.BEIDOU -> Color(0xFFFB8C00)
    Constellation.QZSS -> Color(0xFF00ACC1)
    Constellation.IRNSS -> Color(0xFF6D4C41)
    Constellation.SBAS -> Color(0xFF9E9E9E)
    Constellation.UNKNOWN -> Color(0xFF616161)
}

internal fun gnssQualityColor(q: GnssQuality): Color = when (q) {
    GnssQuality.EXCELLENT -> Color(0xFF43A047)
    GnssQuality.GOOD -> Color(0xFF9CCC65)
    GnssQuality.FAIR -> Color(0xFFFFB300)
    GnssQuality.POOR -> Color(0xFFEF5350)
    GnssQuality.NONE -> Color(0xFF9E9E9E)
}

private fun f1(v: Number?) = v?.let { String.format(Locale.ROOT, "%.1f", it.toDouble()) } ?: MISSING
private fun f0(v: Number?) = v?.let { String.format(Locale.ROOT, "%.0f", it.toDouble()) } ?: MISSING

private fun isL5(s: GnssSatReading) = GnssBands.of(s.carrierFreqHz) == GnssBand.L5

@Composable
fun GnssScreen(vm: SourcesViewModel = hiltViewModel(), extras: GnssViewModel = hiltViewModel()) {
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    Gate(demo, Feature.GNSS) { GnssContent(vm.gnss, demo, extras) }
}

/** What one batch holds, split by kind. */
private class GnssView(val sats: List<GnssSatReading>, val fix: GnssFixReading?, val engine: GnssEngineInfo?)

@Composable
private fun GnssContent(source: RadioSource<GnssReading>, demo: Boolean, extras: GnssViewModel) {
    // Held only while this screen is visible: leaving the tab stops the GNSS engine at once (06-gnss.md).
    HoldSource(source, "ui.gnss")
    val status by source.status.collectAsStateWithLifecycle()
    val batch by latestBatch(source)
    val nowNs by produceState(SystemClock.elapsedRealtimeNanos()) {
        while (true) { value = SystemClock.elapsedRealtimeNanos(); delay(1000) }
    }
    val view = remember(batch) {
        val items = batch?.items.orEmpty()
        GnssView(
            items.filterIsInstance<GnssSatReading>(),
            items.filterIsInstance<GnssFixReading>().lastOrNull(),
            items.filterIsInstance<GnssEngineInfo>().lastOrNull(),
        )
    }
    val summary = GnssSummary.of(view.sats, view.fix, nowNs)
    val pager = rememberPagerState { GNSS_TABS.size }
    LandOnEdge(pager, "gnss")
    val scope = rememberCoroutineScope()
    val measurementState by extras.measurementState.collectAsStateWithLifecycle()
    val phoneInfo by extras.phoneInfo.collectAsStateWithLifecycle()
    val listenerAntennas by extras.listenerAntennas.collectAsStateWithLifecycle()
    val bestFix by extras.bestRecentFix.collectAsStateWithLifecycle()

    // Extra callbacks run only while their page is the settled page and the source is running; removed at once
    // when the page changes, the source stops, or the screen goes away (no linger, like the GNSS source).
    // These are lifecycle effects, not plain DisposableEffects: while the activity is stopped the collected status is
    // frozen, so a quick stop/start (share sheet, S24 T+68) never showed Idle and NMEA stayed registered in the
    // background. ON_STOP now always removes them; ON_START re-registers with the current keys.
    val running = status == SourceStatus.Running
    val settled = pager.settledPage
    val gate = LocalFeatureGate.current
    val measAllowed = gate.isOn(Cap.GNSS_MEASUREMENTS)
    val navAllowed = gate.isOn(Cap.GNSS_NAV_MESSAGES)
    // A feature the capability check cut is never registered with the platform.
    val measOn = settled == PAGE_MEASUREMENTS && running && measAllowed
    LifecycleStartEffect(measOn, demo) {
        extras.showMeasurements(measOn)
        onStopOrDispose { extras.showMeasurements(false) }
    }
    val nmeaState by extras.nmeaState.collectAsStateWithLifecycle()
    val navState by extras.navState.collectAsStateWithLifecycle()
    var navChip by rememberSaveable { mutableStateOf(false) }
    // NMEA runs with the screen (the summary card's 2D/3D comes from GSA); nav messages only on their chip.
    LifecycleStartEffect(running, demo) {
        extras.showNmea(running)
        onStopOrDispose { extras.showNmea(false) }
    }
    val navOn = settled == PAGE_MESSAGES && navChip && running && navAllowed
    LifecycleStartEffect(navOn, demo) {
        extras.showNav(navOn)
        onStopOrDispose { extras.showNav(false) }
    }
    // Phone info is also read on the Messages page (its "Navigation messages" capability explains an empty list).
    val phoneOn = settled == PAGE_PHONE || settled == PAGE_MESSAGES
    LifecycleStartEffect(phoneOn, demo) {
        extras.showPhone(phoneOn)
        onStopOrDispose { extras.showPhone(false) }
    }

    Column(Modifier.padding(horizontal = 16.dp)) {
        StatusBanner(status, "GNSS")
        if (status == SourceStatus.Running && batch == null) {
            Text(
                "Starting the GNSS engine… the first satellites can take a few seconds.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AgeText(ageLabel(batch))
        if (batch != null) SummaryCard(summary, nmeaState.data.fix.fixTypeLabel(nowNs))
        ScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 0.dp) {
            GNSS_TABS.forEachIndexed { i, title ->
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
                0 -> BarsTab(view.sats)
                1 -> SkyTab(view.sats)
                2 -> SatellitesTab(view.sats)
                PAGE_FIX -> FixTab(view.fix, view.engine, summary, { MapsLinkCard(bestFix, nowNs) }) {
                    NmeaFixRows(nmeaState.data.fix, nowNs)
                }
                PAGE_MEASUREMENTS -> if (measAllowed) MeasurementsPage(measurementState, extras::setFullTracking)
                else NotSupported(Cap.GNSS_MEASUREMENTS, gate)
                PAGE_MESSAGES -> MessagesPage(
                    nmeaState, navState, navChip, { navChip = it },
                    phoneInfo?.capabilities?.firstOrNull { it.name == "Navigation messages" }?.value,
                    navCut = if (navAllowed) null else { { NotSupported(Cap.GNSS_NAV_MESSAGES, gate) } },
                )
                else -> GnssPhonePage(phoneInfo, listenerAntennas)
            }
        }
    }
}

/**
 * The headline: signal strength on the left, the fix on the right, and one tile per constellation underneath. The
 * tiles carry the constellation colours, so they are also the colour key for every chart below.
 */
@Composable
private fun SummaryCard(s: GnssSummary, fixType: String?) {
    var explain by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    val gq = GnssQuality.of(s.top4Cn0DbHz, LocalThresholds.current[ThresholdKey.GNSS_CN0])
                    Row(
                        Modifier.clickable { explain = !explain },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("Top-4 C/N0", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Icon(
                            Icons.Outlined.Info, contentDescription = "What is top-4 C/N0",
                            Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        s.top4Cn0DbHz?.let { "${f1(it)} dB-Hz" } ?: MISSING,
                        style = MaterialTheme.typography.headlineMedium, color = gnssQualityColor(gq),
                    )
                    Text(
                        gq.label + if (s.top4Count in 1..3) ", only ${Plural.of(s.top4Count, "satellite")}" else "",
                        style = MaterialTheme.typography.labelMedium, color = gnssQualityColor(gq),
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        // Fix type is the chip's own NMEA GSA mode; without a fresh GSA just "Fix".
                        if (s.hasFix) "${fixType?.takeIf { it == "2D" || it == "3D" }?.let { "$it fix" } ?: "Fix"} ±${f1(s.accuracyM)} m"
                        else "No fix",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (s.hasFix) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Text("${s.satsUsed} of ${s.satsVisible} used", style = MaterialTheme.typography.bodyMedium)
                    Text("Best ${f1(s.maxCn0DbHz)} dB-Hz", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (explain) {
                Text(
                    "Average signal-to-noise density (C/N0) of the 4 strongest satellites. Excellent from 38 dB-Hz, " +
                        "good from 30, fair from 22. Indoors it usually drops below 30.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ConstellationTiles(s)
        }
    }
}

@Composable
private fun ConstellationTiles(s: GnssSummary) {
    val entries = s.perConstellation.entries.sortedBy { it.key.code }
    if (entries.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Used of visible, per system", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            entries.forEach { (c, n) ->
                // The card is surfaceContainerHighest; tiles sit a step darker, inset into it.
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.small) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(8.dp).background(constellationColor(c), MaterialTheme.shapes.extraSmall))
                        Text(c.label, style = MaterialTheme.typography.labelMedium)
                        Text("${n.used}/${n.visible}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
}

// ---- key: drawn symbols next to their meaning, instead of a sentence under the chart ----

@Composable
private fun Key(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun KeyItem(label: String, glyph: DrawScope.(Color) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(16.dp)) { glyph(ink) }
        Text(label, style = MaterialTheme.typography.bodySmall, color = ink)
    }
}

@Composable
private fun KeyNote(text: String) {
    Text(
        text, Modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ---- Bars ----

/** Bar geometry, shared by the fixed scale on the left and the scrolling chart. */
private val BAR_CHART_HEIGHT = 230.dp
private val BAR_TOP = 12.dp
private val BAR_BOTTOM_ROOM = 44.dp

private fun DrawScope.barY(dbHz: Double): Float {
    val top = BAR_TOP.toPx()
    val bottom = size.height - BAR_BOTTOM_ROOM.toPx()
    return bottom - (dbHz.coerceIn(0.0, CHART_MAX_DBHZ) / CHART_MAX_DBHZ * (bottom - top)).toFloat()
}

private class PlacedBar(val x: Float, val sig: GnssSatReading)
private class PlacedLabel(val centerX: Float, val text: TextLayoutResult)
private class PlacedGroup(val x0: Float, val x1: Float, val constellation: Constellation, val name: TextLayoutResult)
private class BarLayout(val width: Dp, val bars: List<PlacedBar>, val svids: List<PlacedLabel>, val groups: List<PlacedGroup>)

/**
 * Left to right: constellation blocks, satellites inside them, and the signals of one satellite touching each other
 * (so a dual-frequency satellite reads as one pair). Each block is at least as wide as its name.
 */
private fun Density.layoutBars(groups: List<ConstellationBars>, measurer: TextMeasurer, num: TextStyle, name: TextStyle): BarLayout {
    val barW = 12.dp.toPx()
    val pairGap = 2.dp.toPx()
    val satGap = 7.dp.toPx()
    val groupGap = 20.dp.toPx()
    val lead = 6.dp.toPx()
    val bars = mutableListOf<PlacedBar>()
    val svids = mutableListOf<PlacedLabel>()
    val spans = mutableListOf<PlacedGroup>()
    var x = lead
    groups.forEachIndexed { gi, g ->
        if (gi > 0) x += groupGap
        val x0 = x
        g.sats.forEachIndexed { si, s ->
            if (si > 0) x += satGap
            val n = s.signals.size
            val satW = n * barW + (n - 1) * pairGap
            val label = measurer.measure("${s.svid}", num)
            val slot = maxOf(satW, label.size.width.toFloat())
            val bx = x + (slot - satW) / 2
            s.signals.forEachIndexed { k, sig -> bars += PlacedBar(bx + k * (barW + pairGap), sig) }
            svids += PlacedLabel(x + slot / 2, label)
            x += slot
        }
        val nameText = measurer.measure(g.constellation.label, name)
        if (x - x0 < nameText.size.width) x = x0 + nameText.size.width
        spans += PlacedGroup(x0, x, g.constellation, nameText)
    }
    return BarLayout((x + lead).toDp(), bars, svids, spans)
}

@Composable
private fun BarsTab(sats: List<GnssSatReading>) {
    val groups = remember(sats) { GnssChartLayout.groups(sats) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp)) {
        if (groups.isEmpty()) {
            Text(NO_SATS, style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        BarChart(groups)
        Key {
            KeyItem("used in fix") { c -> drawRoundRect(c, Offset(4.dp.toPx(), 2.dp.toPx()), Size(8.dp.toPx(), 12.dp.toPx()), CornerRadius(2f)) }
            KeyItem("not used") { c ->
                drawRoundRect(c, Offset(4.dp.toPx(), 2.dp.toPx()), Size(8.dp.toPx(), 12.dp.toPx()), CornerRadius(2f), style = Stroke(1.5.dp.toPx()))
            }
            KeyItem("L5 / E5a / B2a signal (lighter)") { c ->
                drawRoundRect(c, Offset(1.dp.toPx(), 2.dp.toPx()), Size(6.dp.toPx(), 12.dp.toPx()), CornerRadius(2f))
                drawRoundRect(c.copy(alpha = L5_ALPHA), Offset(9.dp.toPx(), 2.dp.toPx()), Size(6.dp.toPx(), 12.dp.toPx()), CornerRadius(2f))
            }
        }
        KeyNote("Touching bars are one satellite on two frequencies. Swipe the chart sideways to see every system.")
    }
}

@Composable
private fun BarChart(groups: List<ConstellationBars>) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val pageBg = MaterialTheme.colorScheme.background
    val num = TextStyle(fontFamily = Plex, fontSize = 10.sp, color = ink)
    val name = TextStyle(fontFamily = Plex, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val scale = TextStyle(fontFamily = Plex, fontSize = 9.sp, color = muted, textAlign = TextAlign.End)
    val layout = remember(groups, density, ink) { with(density) { layoutBars(groups, measurer, num, name) } }
    val gnssT = LocalThresholds.current[ThresholdKey.GNSS_CN0]
    val thresholds = listOf(gnssT.excellent to "excellent", gnssT.good to "good", gnssT.fair to "fair")
    val scroll = rememberScrollState()
    // Dragging back to the first bar must not run on into the previous tab.
    val keepAtStart = remember(scroll) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (scroll.maxValue > 0 && available.x > 0f) Offset(available.x, 0f) else Offset.Zero
        }
    }
    Row(Modifier.fillMaxWidth().height(BAR_CHART_HEIGHT)) {
        // Fixed scale: stays put while the bars scroll. Quality word above each line, its value below.
        Canvas(Modifier.width(56.dp).fillMaxHeight()) {
            val right = size.width - 4.dp.toPx()
            drawText(measurer, "dB-Hz", Offset(0f, 0f), scale, size = Size(right, 14.dp.toPx()))
            for ((t, word) in thresholds) {
                val y = barY(t)
                drawLine(grid, Offset(right - 4.dp.toPx(), y), Offset(size.width, y), 1f)
                drawText(measurer, word, Offset(0f, y - 13.dp.toPx()), scale, size = Size(right - 6.dp.toPx(), 13.dp.toPx()))
                drawText(measurer, f0(t), Offset(0f, y + 1.dp.toPx()), scale, size = Size(right - 6.dp.toPx(), 13.dp.toPx()))
            }
            val base = barY(0.0)
            drawText(measurer, "0", Offset(0f, base - 6.dp.toPx()), scale, size = Size(right - 6.dp.toPx(), 13.dp.toPx()))
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxHeight().nestedScroll(keepAtStart).horizontalScroll(scroll)) {
                Canvas(Modifier.width(layout.width).fillMaxHeight()) {
                    val bottom = barY(0.0)
                    for ((t, _) in thresholds) {
                        val y = barY(t)
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                    }
                    drawLine(grid, Offset(0f, bottom), Offset(size.width, bottom), 2f)
                    val w = 12.dp.toPx()
                    for (b in layout.bars) {
                        val y = barY(b.sig.cn0DbHz?.value ?: 0.0)
                        val base = constellationColor(b.sig.constellation)
                        val color = if (isL5(b.sig)) base.copy(alpha = L5_ALPHA) else base
                        if (b.sig.usedInFix) {
                            drawRoundRect(color, Offset(b.x, y), Size(w, bottom - y), CornerRadius(3f))
                        } else {
                            val sw = 1.5.dp.toPx()
                            drawRoundRect(
                                color, Offset(b.x + sw / 2, y + sw / 2), Size(w - sw, (bottom - y - sw).coerceAtLeast(1f)),
                                CornerRadius(3f), style = Stroke(sw),
                            )
                        }
                    }
                    for (l in layout.svids) drawText(l.text, topLeft = Offset(l.centerX - l.text.size.width / 2, bottom + 3.dp.toPx()))
                    for (g in layout.groups) {
                        val c = constellationColor(g.constellation)
                        val y = bottom + 21.dp.toPx()
                        drawLine(c, Offset(g.x0, y), Offset(g.x1, y), 2.dp.toPx())
                        drawText(g.name, color = c, topLeft = Offset((g.x0 + g.x1) / 2 - g.name.size.width / 2, y + 3.dp.toPx()))
                    }
                }
            }
            // Fade at the edge that still has bars beyond it, so the chart reads as scrollable.
            if (scroll.canScrollForward) {
                Box(
                    Modifier.align(Alignment.CenterEnd).width(32.dp).fillMaxHeight()
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, pageBg))),
                )
            }
            if (scroll.canScrollBackward) {
                Box(
                    Modifier.align(Alignment.CenterStart).width(16.dp).fillMaxHeight()
                        .background(Brush.horizontalGradient(listOf(pageBg, Color.Transparent))),
                )
            }
        }
    }
}

// ---- Sky ----

private class SkyDot(val sat: GnssSatReading, val used: Boolean, val at: Offset, val radius: Float)

@Composable
private fun SkyTab(sats: List<GnssSatReading>) {
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurface
    val grid = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // One dot per satellite, from its strongest signal.
    val perSat = sats.groupBy { it.constellation to it.svid }.values
        .map { sigs -> sigs.maxBy { it.cn0DbHz?.value ?: 0.0 } to sigs.any { it.usedInFix } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp)) {
        if (perSat.isEmpty()) Text(NO_SATS, style = MaterialTheme.typography.bodyMedium)
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val cx = size.width / 2
            val cy = size.height / 2
            val r = size.minDimension / 2 - 18.dp.toPx()
            val compass = TextStyle(fontFamily = Plex, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = muted)
            val ring = TextStyle(fontFamily = Plex, fontSize = 9.sp, color = muted)
            val num = TextStyle(fontFamily = Plex, fontSize = 10.sp, color = ink)
            for (el in listOf(0, 30, 60)) drawCircle(grid, r * (90 - el) / 90f, Offset(cx, cy), style = Stroke(1.5f))
            drawLine(grid, Offset(cx - r, cy), Offset(cx + r, cy), 1f)
            drawLine(grid, Offset(cx, cy - r), Offset(cx, cy + r), 1f)
            drawText(measurer, "N", Offset(cx - 4.dp.toPx(), cy - r - 17.dp.toPx()), compass)
            drawText(measurer, "S", Offset(cx - 4.dp.toPx(), cy + r + 1.dp.toPx()), compass)
            drawText(measurer, "E", Offset(cx + r + 4.dp.toPx(), cy - 8.dp.toPx()), compass)
            drawText(measurer, "W", Offset(cx - r - 14.dp.toPx(), cy - 8.dp.toPx()), compass)
            val ringLabels = listOf("30°" to r * 60 / 90f, "60°" to r * 30 / 90f).map { (t, rr) ->
                val m = measurer.measure(t, ring)
                val at = Offset(cx + 3.dp.toPx(), cy - rr + 1.dp.toPx())
                drawText(m, topLeft = at)
                LabelBox(at.x, at.y, at.x + m.size.width, at.y + m.size.height)
            }

            val dots = perSat.mapNotNull { (s, used) ->
                val el = s.elevationDeg ?: return@mapNotNull null
                val az = s.azimuthDeg ?: return@mapNotNull null
                if (el < 0f) return@mapNotNull null
                val rr = r * (90f - el.coerceAtMost(90f)) / 90f
                val a = Math.toRadians(az.toDouble())
                val cn0 = s.cn0DbHz?.value ?: 0.0
                val radius = if (cn0 <= 0.0) 3.dp.toPx() else (3 + (cn0.coerceIn(0.0, CHART_MAX_DBHZ) / CHART_MAX_DBHZ) * 9).dp.toPx()
                SkyDot(s, used, Offset(cx + rr * sin(a).toFloat(), cy - rr * cos(a).toFloat()), radius)
            }.sortedByDescending { it.sat.cn0DbHz?.value ?: 0.0 }
            // Labels avoid every dot and every label already placed (strongest satellites choose first).
            val occupied = (ringLabels + dots.map { LabelBox(it.at.x - it.radius, it.at.y - it.radius, it.at.x + it.radius, it.at.y + it.radius) }).toMutableList()
            for (d in dots) {
                val color = constellationColor(d.sat.constellation)
                when {
                    (d.sat.cn0DbHz?.value ?: 0.0) <= 0.0 -> drawCircle(grid, d.radius, d.at, style = Stroke(1.5f))
                    d.used -> drawCircle(color, d.radius, d.at)
                    else -> drawCircle(color, d.radius - 1.dp.toPx(), d.at, style = Stroke(2.dp.toPx()))
                }
            }
            for (d in dots) {
                val text = measurer.measure("${d.sat.svid}", num)
                val box = GnssChartLayout.placeLabel(d.at.x, d.at.y, d.radius, text.size.width.toFloat(), text.size.height.toFloat(), occupied)
                occupied += box
                drawText(text, topLeft = Offset(box.left, box.top))
            }
        }
        Key {
            KeyItem("used in fix") { c -> drawCircle(c, 6.dp.toPx()) }
            KeyItem("not used") { c -> drawCircle(c, 5.dp.toPx(), style = Stroke(2.dp.toPx())) }
            KeyItem("no signal") { _ -> drawCircle(grid, 3.dp.toPx(), style = Stroke(1.5f)) }
            KeyItem("bigger = stronger") { c ->
                drawCircle(c, 2.dp.toPx(), Offset(3.dp.toPx(), center.y))
                drawCircle(c, 5.dp.toPx(), Offset(11.dp.toPx(), center.y))
            }
        }
        KeyNote("Centre is straight overhead, the outer ring is the horizon. Colours are the systems in the card above.")
    }
}

// ---- Satellites ----

/** Column widths of the satellite table; the system column takes what is left. */
private object Col {
    val SV = 28.dp
    val SIG = 46.dp
    val CN0 = 42.dp
    val BB = 40.dp
    val EL = 32.dp
    val AZ = 34.dp
    val FIX = 36.dp
    val ORBIT = 36.dp
}

@Composable
private fun SatCells(
    system: @Composable () -> Unit, sv: String, sig: String, cn0: String, bb: String, el: String, az: String, fix: String,
    orbit: String, style: TextStyle, color: Color, modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { system() }
        Cell(sv, Col.SV, style, color)
        Cell(sig, Col.SIG, style, color, TextAlign.Center)
        Cell(cn0, Col.CN0, style, color)
        Cell(bb, Col.BB, style, color)
        Cell(el, Col.EL, style, color)
        Cell(az, Col.AZ, style, color)
        Cell(fix, Col.FIX, style, color, TextAlign.Center)
        Cell(orbit, Col.ORBIT, style, color, TextAlign.Center)
    }
}

@Composable
private fun Cell(text: String, w: Dp, style: TextStyle, color: Color, align: TextAlign = TextAlign.End) =
    Text(text, Modifier.width(w), style = style, color = color, textAlign = align, maxLines = 1, overflow = TextOverflow.Clip)

@Composable
private fun SatellitesTab(sats: List<GnssSatReading>) {
    // Rows re-sort by C/N0 every second; while a finger is on the table (and 2 s after) the order is held so a tap
    // lands on the row it was aimed at (build 20b, F20-6).
    val touch = remember { ListTouch() }
    val previous = remember { mutableListOf<String>() }
    val hold = touch.holdsOrder(SystemClock.uptimeMillis())
    val list = HeldOrder.apply(sats.sortedByDescending { it.cn0DbHz?.value ?: -1.0 }, previous.toList(), hold) { satKey(it) }
    SideEffect { previous.clear(); previous.addAll(list.map(::satKey)) }
    val body = MaterialTheme.typography.bodySmall
    val head = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val onTrack = LocalOpenTrack.current
    // Tap a row to select it; its Track bar is pinned above the table because the rows re-sort every second.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = list.firstOrNull { "${it.constellation}-${it.svid}-${it.carrierFreqHz}" == open }
    Column(Modifier.fillMaxSize()) {
    if (open != null) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                selected?.let { "${it.constellation.label} ${it.svid} " + (GnssBands.signalName(it.constellation, it.carrierFreqHz) ?: "") }
                    ?: "Selected satellite not in view",
                Modifier.weight(1f), style = body, color = muted,
            )
            if (selected != null) TextButton(onClick = { onTrack(TrackTarget.GnssSat.of(selected)) }) { Text("Track") }
            TextButton(onClick = { open = null }) { Text("Close") }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(top = 8.dp).trackTouch(touch),
    ) {
        item {
            SatCells(
                { Text("System", style = head, color = muted) },
                "SV", "Signal", "C/N0", "Base", "Elev", "Azim", "Fix", "Orbit", head, muted,
            )
            HorizontalDivider()
        }
        if (list.isEmpty()) item { Text(NO_SATS, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        items(list, key = { "${it.constellation}-${it.svid}-${it.carrierFreqHz}" }) { s ->
            val key = "${s.constellation}-${s.svid}-${s.carrierFreqHz}"
            val sig = GnssBands.signalName(s.constellation, s.carrierFreqHz)
                ?: s.carrierFreqHz?.let { f0(it / 1e6) } ?: MISSING
            val orbit = listOfNotNull("A".takeIf { s.hasAlmanac }, "E".takeIf { s.hasEphemeris }).joinToString(" ").ifEmpty { "–" }
            SatCells(
                {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).background(constellationColor(s.constellation), MaterialTheme.shapes.extraSmall))
                        Text(s.constellation.label, style = body, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                "${s.svid}", sig, f1(s.cn0DbHz?.value), f1(s.basebandCn0DbHz), f0(s.elevationDeg), f0(s.azimuthDeg),
                if (s.usedInFix) "yes" else "–", orbit, body, if (s.usedInFix) ink else muted,
                Modifier
                    .then(if (open == key) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
                    .clickable { open = if (open == key) null else key },
            )
        }
        item {
            Column(Modifier.padding(top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Columns", style = MaterialTheme.typography.titleSmall)
                ValueRow("SV", "satellite number")
                ValueRow("Signal", "from the carrier frequency (MHz when not known)")
                ValueRow("C/N0", "signal-to-noise density, dB-Hz")
                ValueRow("Base", "baseband C/N0, dB-Hz")
                ValueRow("Elev / Azim", "degrees above horizon / from north")
                ValueRow("Fix", "used in the position fix")
                ValueRow("Orbit", "A = almanac, E = ephemeris held")
            }
        }
    }
    }
}

// ---- Fix ----

@Composable
private fun FixTab(
    fix: GnssFixReading?, engine: GnssEngineInfo?, s: GnssSummary, mapsLink: @Composable () -> Unit,
    chipFix: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp)) {
        mapsLink()
        Text("Location fix", style = MaterialTheme.typography.titleMedium)
        if (fix == null) {
            Text("No fix since the GNSS screen opened.", style = MaterialTheme.typography.bodyMedium)
        } else {
            ValueRow("State", if (s.hasFix) "Current" else "Old (${f0(s.fixAgeNs?.div(1e9))} s ago)")
            ValueRow("Latitude", String.format(Locale.ROOT, "%.6f°", fix.latitudeDeg))
            ValueRow("Longitude", String.format(Locale.ROOT, "%.6f°", fix.longitudeDeg))
            ValueRow("Horizontal accuracy", fix.horizontalAccuracyM?.let { "${f1(it)} m" } ?: MISSING)
            ValueRow("Altitude (ellipsoid)", fix.altitudeM?.let { "${f1(it)} m" } ?: MISSING)
            ValueRow("Vertical accuracy", fix.verticalAccuracyM?.let { "${f1(it)} m" } ?: MISSING)
            ValueRow("Altitude (sea level)", fix.mslAltitudeM?.let { "${f1(it)} m" } ?: MISSING)
            ValueRow("Sea-level accuracy", fix.mslAltitudeAccuracyM?.let { "${f1(it)} m" } ?: MISSING)
            ValueRow("Speed", fix.speedMps?.let { String.format(Locale.ROOT, "%.2f m/s", it) } ?: MISSING)
            ValueRow("Speed accuracy", fix.speedAccuracyMps?.let { String.format(Locale.ROOT, "%.2f m/s", it) } ?: MISSING)
            ValueRow("Bearing", fix.bearingDeg?.let { "${f1(it)}°" } ?: MISSING)
            ValueRow("Bearing accuracy", fix.bearingAccuracyDeg?.let { "${f1(it)}°" } ?: MISSING)
            ValueRow("Fix time (UTC)", Instant.ofEpochMilli(fix.fixTimeMs).toString())
            ValueRow("Time uncertainty", fix.elapsedUncertaintyNs?.let { "${f0(it / 1000.0)} µs" } ?: MISSING)
            ValueRow("Provider", fix.provider ?: MISSING)
            ValueRow("Satellites (provider extra)", fix.extrasSatellites?.toString() ?: MISSING)
            ValueRow("Mock location", when (fix.isMock) { true -> "yes"; false -> "no"; null -> MISSING })
        }
        chipFix()
        Text("GNSS engine", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
        ValueRow("Engine", when (engine?.engineRunning) { true -> "running"; false -> "stopped"; null -> MISSING })
        ValueRow("Time to first fix", engine?.ttffMs?.let { "${f1(it / 1000.0)} s" } ?: MISSING)
        ValueRow("Status updates", engine?.statusCallbacks?.toString() ?: MISSING)
        ValueRow("Satellites listed", "${s.satsListed}")
        ValueRow("Signals listed", "${s.signalsListed}")
        ValueRow("L5 / E5a / B2a signals", "${s.l5Signals}")
        Text(
            "Coordinates are shown on this screen only, and leave it only in a Maps link you share yourself. " +
                "They are never written to dumps, logs or survey data.",
            Modifier.padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
