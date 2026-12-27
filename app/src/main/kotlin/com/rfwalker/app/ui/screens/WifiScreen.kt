package com.rfwalker.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import com.rfwalker.core.format.Plural
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.permissions.Feature
import com.rfwalker.app.ui.LandOnEdge
import com.rfwalker.app.ui.tabEdgeSwipe
import com.rfwalker.app.ui.WifiUiState
import com.rfwalker.app.ui.isChangingConfigurations
import com.rfwalker.app.ui.WifiViewModel
import com.rfwalker.app.radio.wifi.RttController
import com.rfwalker.app.radio.wifi.RttUiState
import com.rfwalker.core.wifi.RttStats
import com.rfwalker.app.ui.capability.LocalFeatureGate
import com.rfwalker.app.ui.capability.NotSupported
import com.rfwalker.app.ui.capability.NotSupportedLine
import com.rfwalker.app.ui.theme.Plex
import com.rfwalker.core.capability.Feature as Cap
import androidx.lifecycle.compose.LifecycleStartEffect
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiPhoneCaps
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.wifi.ApEntry
import com.rfwalker.core.wifi.ChannelScore
import com.rfwalker.core.wifi.Congestion
import com.rfwalker.core.wifi.RssiPoint
import com.rfwalker.core.wifi.SsidColors
import com.rfwalker.core.wifi.WifiBand
import com.rfwalker.core.wifi.WifiChannels
import com.rfwalker.core.wifi.WifiSecurityParser
import com.rfwalker.core.wifi.isHiddenSsid
import com.rfwalker.core.wifi.OuiTable
import com.rfwalker.core.wifi.wifiStandardLabel
import java.util.Locale

private const val HIDDEN = "<hidden>"
private val WIFI_TABS = listOf("List", "Channels", "Stats", "Connected", "Direct")
private const val DIRECT_PAGE = 4

@Composable
fun WifiScreen(vm: WifiViewModel = hiltViewModel()) {
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    Gate(demo, Feature.WIFI) { WifiContent(vm) }
}

@Composable
private fun WifiContent(vm: WifiViewModel) {
    HoldSource(vm.source, "ui.wifi")
    val status by vm.source.status.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val watched by vm.watched.collectAsStateWithLifecycle()
    val oui by vm.oui.collectAsStateWithLifecycle()
    val caps by vm.phoneCaps.collectAsStateWithLifecycle()
    val rtt by vm.rttState.collectAsStateWithLifecycle()
    val p2p by vm.p2pState.collectAsStateWithLifecycle()
    val gate = LocalFeatureGate.current
    // RTT and Wi-Fi Direct never run in the background: leaving the screen stops both. Rotation is not leaving.
    val context = LocalContext.current
    LifecycleStartEffect(vm) {
        onStopOrDispose { if (!context.isChangingConfigurations()) { vm.setRtt(false); vm.stopP2p() } }
    }
    val pager = rememberPagerState { WIFI_TABS.size }
    LandOnEdge(pager, "wifi")
    // Wi-Fi Direct discovery runs only while its own sub-view is shown.
    LaunchedEffect(pager.settledPage) { if (pager.settledPage != DIRECT_PAGE) vm.stopP2p() }
    val scope = rememberCoroutineScope()
    val nowNs by tickingNowNs()

    Column(Modifier.padding(horizontal = 16.dp)) {
        val s = status
        if (s is SourceStatus.Throttled) ThrottleBanner(s.nextAllowedAtElapsedMs, nowNs)
        else StatusBanner(s, "Wi-Fi")
        LowPowerBanner(com.rfwalker.core.source.SourceId.WIFI)
        state.lastScanElapsedNs?.let { scanNs ->
            val ageS = ((nowNs - (state.lastScanMeasuredNs ?: scanNs)) / 1_000_000_000L).coerceAtLeast(0)
            Text(
                "Scan list from $ageS s ago · ${Plural.of(state.aps.count { it.missingForSec == null }, "AP")}",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Scrollable so five labels never clip, whatever the phone's font size (owner decision 2).
        ScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 0.dp) {
            WIFI_TABS.forEachIndexed { i, title ->
                // Own content instead of `text =`: the default text slot adds 16 dp padding each side, which clipped
                // "Connected" with wider phone fonts (owner's S24). Ellipsis is the last resort.
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }) {
                    Text(
                        title, Modifier.padding(vertical = 12.dp, horizontal = 4.dp), maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (pager.currentPage == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val ssids = state.aps.mapNotNull { it.latest.ssid?.takeIf { s -> s.isNotEmpty() } }.toSet()
        val colors = remember(ssids) { SsidPaletteMap(SsidColors.assign(ssids, SsidPalette.size)) }
        // Swipe left and right to change view.
        CompositionLocalProvider(LocalSsidColors provides colors) {
            HorizontalPager(pager, Modifier.fillMaxSize().tabEdgeSwipe(), beyondViewportPageCount = 1, verticalAlignment = androidx.compose.ui.Alignment.Top) { page ->
                when (page) {
                    0 -> ApList(state, watched, nowNs, oui, rtt, vm::setRtt) { ssid, on -> vm.setWatched(ssid, on) }
                    1 -> ChannelsTab(state, watched)
                    2 -> StatsTab(state)
                    3 -> ConnectedTab(state, nowNs, caps)
                    else -> if (gate.isOn(Cap.WIFI_DIRECT)) DirectTab(p2p, nowNs, vm::scanP2p, vm::stopP2p)
                    else NotSupported(Cap.WIFI_DIRECT, gate)
                }
            }
        }
    }
}

@Composable
private fun tickingNowNs() = produceState(SystemClock.elapsedRealtimeNanos()) {
    while (true) {
        value = SystemClock.elapsedRealtimeNanos()
        kotlinx.coroutines.delay(1000)
    }
}

/** One quiet line. No button: Developer options make banking apps refuse to run, so the app does not push them. */
@Composable
private fun ThrottleBanner(nextAllowedAtElapsedMs: Long, nowNs: Long) {
    val secs = ((nextAllowedAtElapsedMs - nowNs / 1_000_000L) / 1000).coerceAtLeast(0)
    Text(
        "Android limits scans to 4 per 2 min · next scan in $secs s",
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary,
    )
}

// ---------- helpers ----------

private fun ssidOf(ap: WifiApReading) = ap.ssid?.takeIf { it.isNotBlank() && !isHiddenSsid(it) } ?: HIDDEN
private fun freqInt(ap: WifiApReading) = ap.freqMhz.value.toInt()

private fun channelText(ap: WifiApReading): String {
    val f = freqInt(ap)
    val band = WifiChannels.bandOf(f)?.label ?: MISSING
    val ch = WifiChannels.channelOf(f)?.let { "ch $it" } ?: MISSING
    val width = WifiChannels.widthMhz(ap.channelWidthCode)?.let { w ->
        if (ap.channelWidthCode == WifiChannels.WIDTH_80_80) "80+80 MHz" else "$w MHz"
    } ?: MISSING
    val dfs = if (WifiChannels.isDfs(f)) " · DFS" else ""
    return "$band · $ch · $width$dfs"
}

private fun securityText(ap: WifiApReading) = if (ap.capabilities.isBlank()) MISSING else WifiSecurityParser.parse(ap.capabilities).label

private val SsidPalette = listOf(
    Color(0xFF4FC3F7), Color(0xFFFFB74D), Color(0xFF81C784), Color(0xFFBA68C8), Color(0xFFE57373),
    Color(0xFFFFF176), Color(0xFF4DB6AC), Color(0xFFF06292), Color(0xFFA1887F), Color(0xFF9575CD),
    Color(0xFFAED581), Color(0xFFFF8A65), Color(0xFF64B5F6), Color(0xFFDCE775),
)
private val HiddenGrey = Color(0xFF9E9E9E)

/** Colours for the SSIDs on screen: each keeps its colour between scans, and no two share one while 14 suffice. */
private class SsidPaletteMap(private val index: Map<String, Int>) {
    fun of(ap: WifiApReading): Color {
        val s = ap.ssid
        if (s.isNullOrEmpty()) return HiddenGrey
        return SsidPalette[index[s] ?: Math.floorMod(s.hashCode(), SsidPalette.size)]
    }
}

private val LocalSsidColors = staticCompositionLocalOf { SsidPaletteMap(emptyMap()) }

private fun rssiFraction(rssiDbm: Int) = ((rssiDbm + 100) / 80f).coerceIn(0f, 1f)

// ---------- List ----------

@Composable
private fun ApList(
    state: WifiUiState, watched: Set<String>, nowNs: Long, oui: OuiTable,
    rtt: RttUiState, onRtt: (Boolean) -> Unit, onWatch: (String, Boolean) -> Unit,
) {
    val pal = LocalSsidColors.current
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    val connected = state.link?.bssid
    val sorted = state.aps.sortedWith(
        compareBy<ApEntry> { it.missingForSec != null }.thenByDescending { it.latest.rssiDbm.value },
    )
    if (sorted.isEmpty()) {
        Text(
            "No access points yet. The first scan can take a few seconds.",
            Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    LazyColumn(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "star-hint") {
            Text(
                "Tap a card for all its details. Tap ☆ to mark a network as yours (left out of Best channel, used by the survey).",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "rtt") {
            val gate = LocalFeatureGate.current
            if (!gate.isOn(Cap.WIFI_RTT)) NotSupportedLine(Cap.WIFI_RTT, gate)
            else RttBar(sorted.any { it.latest.is80211mcResponder || it.latest.is80211azResponder }, rtt, onRtt) }
        items(sorted, key = { it.latest.bssid }) { e ->
            val ap = e.latest
            val missing = e.missingForSec != null
            val isOpen = ap.bssid in expanded
            Card(
                onClick = { expanded = if (isOpen) expanded - ap.bssid else expanded + ap.bssid },
                modifier = Modifier.fillMaxWidth().alpha(if (missing) 0.5f else 1f),
                colors = CardDefaults.cardColors(
                    containerColor = if (ap.bssid == connected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(ssidOf(ap), color = pal.of(ap), style = MaterialTheme.typography.titleLarge)
                            val name = ap.ssid
                            if (!name.isNullOrEmpty()) {
                                val on = name in watched
                                IconButton(onClick = { onWatch(name, !on) }) {
                                    Icon(
                                        if (on) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = if (on) "Stop watching $name" else "Watch $name",
                                    )
                                }
                            }
                        }
                        Text(ap.rssiDbm.label(), style = MaterialTheme.typography.titleLarge)
                    }
                    if (missing) {
                        Text(
                            "not seen for ${e.missingForSec} s",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error,
                        )
                    }
                    val apRtt = rtt.results[ap.bssid.lowercase()] ?: rtt.results[ap.bssid].orEmpty()
                    val dist = if (apRtt.isEmpty()) null else RttStats.summarize(apRtt).medianMm
                    Text(
                        "${channelText(ap)} · ${securityText(ap)} · ${wifiStandardLabel(ap.standardCode)}" +
                            (if (ap.is80211mcResponder) " · 802.11mc" else "") + (if (ap.is80211azResponder) " · 802.11az" else "") +
                            (dist?.let { " · ≈ ${RttStats.metres(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        ap.bssid + if (ap.bssid == connected) "  ·  Connected" else "",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RssiSparkline(e.history, nowNs, pal.of(ap), 300_000_000_000L)
                    if (isOpen) ApDetails(ap, oui, apRtt)
                }
            }
        }
    }
}

/** "Measure distance" switch, or why there is none. RTT runs 1 Hz only while this is on. */
@Composable
private fun RttBar(anyResponder: Boolean, rtt: RttUiState, onRtt: (Boolean) -> Unit) {
    Column {
        if (!anyResponder && !rtt.running) {
            Text(
                RttController.NO_RESPONDERS,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Switch(checked = rtt.running, onCheckedChange = onRtt)
                Text(
                    "  Measure distance (Wi-Fi RTT, 1 per second)",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        rtt.message?.takeIf { it != RttController.NO_RESPONDERS || rtt.running }?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

/** Fixed -100 to -30 dBm line over [windowNs], so lines of different APs compare by eye. */
@Composable
private fun RssiSparkline(points: List<RssiPoint>, nowNs: Long, color: Color, windowNs: Long) {
    val axis = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(36.dp).padding(top = 4.dp)) {
        drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        if (points.size < 2) return@Canvas
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = (size.width * (1.0 - (nowNs - p.elapsedNs).toDouble() / windowNs)).toFloat().coerceIn(0f, size.width)
            val y = size.height * (1f - ((p.rssiDbm + 100) / 70f).coerceIn(0f, 1f))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 3f, join = StrokeJoin.Round))
    }
}

// ---------- Channels ----------

private data class Shape(val ap: WifiApReading, val x0: Float, val x1: Float, val top: Float)

@Composable
private fun ChannelsTab(state: WifiUiState, watched: Set<String>) {
    val pal = LocalSsidColors.current
    var bandIndex by rememberSaveable { mutableIntStateOf(1) }
    var widthMhz by rememberSaveable { mutableIntStateOf(20) }
    var selectedBssid by remember { mutableStateOf<String?>(null) }
    val band = WifiBand.entries[bandIndex]
    // Keyed on the scan list, so the once-a-second link update does not rebuild them.
    val present = remember(state.aps) { state.aps.filter { it.missingForSec == null }.map { it.latest } }
    val inBand = remember(state.aps, band) { state.aps.map { it.latest }.filter { WifiChannels.bandOf(freqInt(it)) == band } }
    val strongestFirst = remember(inBand) { inBand.sortedByDescending { it.rssiDbm.value } }
    val selected = inBand.firstOrNull { it.bssid == selectedBssid }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WifiBand.entries.forEachIndexed { i, b ->
                FilterChip(selected = bandIndex == i, onClick = { bandIndex = i; selectedBssid = null }, label = { Text(b.label) })
            }
        }
        ChannelGraph(band, inBand, state.link?.bssid, selectedBssid) { selectedBssid = it }
        // Easier than the graph when shapes overlap: one chip per access point, strongest first, in its own colour.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            strongestFirst.forEach { ap ->
                val isSel = ap.bssid == selectedBssid
                val c = pal.of(ap)
                FilterChip(
                    selected = isSel,
                    onClick = { selectedBssid = if (isSel) null else ap.bssid },
                    label = { Text("${ssidOf(ap)} ${ap.rssiDbm.value}", color = if (isSel) Color.Black else c) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true, selected = isSel, borderColor = c.copy(alpha = 0.6f), selectedBorderColor = c,
                    ),
                )
            }
        }
        Text(
            "● on a peak = the network you are connected to",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (selected != null) {
            Card(Modifier.fillMaxWidth(), border = androidx.compose.foundation.BorderStroke(2.dp, pal.of(selected))) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(ssidOf(selected), color = pal.of(selected), style = MaterialTheme.typography.titleLarge)
                        Text(selected.rssiDbm.label(), style = MaterialTheme.typography.titleLarge)
                    }
                    ValueRow("Channel", channelText(selected))
                    ValueRow("Security", securityText(selected))
                    ValueRow("BSSID", selected.bssid)
                }
            }
        } else if (inBand.isNotEmpty()) {
            Text("Tap a shape or a name for details.", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("No access points on ${band.label} in the latest scan.", style = MaterialTheme.typography.bodyMedium)
        }
        Congestion(band, present, watched, widthMhz) { widthMhz = it }
    }
}

@Composable
private fun ChannelGraph(band: WifiBand, aps: List<WifiApReading>, connectedBssid: String?, selectedBssid: String?, onSelect: (String?) -> Unit) {
    val pal = LocalSsidColors.current
    // The default cache (8) is smaller than the number of labels, so every draw would measure them all again.
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val (lowMhz, highMhz) = when (band) {
        WifiBand.GHZ_2_4 -> 2395.0 to 2495.0
        WifiBand.GHZ_5 -> 5150.0 to 5900.0
        WifiBand.GHZ_6 -> 5925.0 to 7125.0
    }
    val shapes = remember { mutableStateOf(emptyList<Shape>()) }
    val labelStyle = TextStyle(fontFamily = Plex, fontSize = 9.sp, color = labelColor)
    val nameStyle = TextStyle(fontFamily = Plex, fontSize = 10.sp, color = Color.White)
    val labelled: List<Pair<Int, Int>> = remember(band) {
        when (band) {
            WifiBand.GHZ_2_4 -> (1..13).map { it to WifiChannels.freqOf(band, it) }
            else -> Congestion.candidates(band, 20).map { it.channel to it.centerMhz }
        }
    }
    val sorted = remember(aps) { aps.sortedBy { it.rssiDbm.value } }

    Canvas(
        Modifier.fillMaxWidth().height(260.dp).pointerInput(Unit) {
            detectTapGestures { tap ->
                // Among the shapes under the finger's x, take the one whose peak is closest to where it touched.
                val slop = 6.dp.toPx()
                val hit = shapes.value.filter { tap.x in (it.x0 - slop)..(it.x1 + slop) }.minByOrNull { kotlin.math.abs(it.top - tap.y) }
                onSelect(hit?.ap?.bssid)
            }
        },
    ) {
        val left = 34.dp.toPx()
        val bottom = size.height - 18.dp.toPx()
        val top = 6.dp.toPx()
        fun xOf(mhz: Double) = left + ((mhz - lowMhz) / (highMhz - lowMhz) * (size.width - left)).toFloat()
        fun yOf(dbm: Int) = bottom - rssiFraction(dbm) * (bottom - top)

        listOf(-90, -70, -50, -30).forEach { dbm ->
            drawLine(grid, Offset(left, yOf(dbm)), Offset(size.width, yOf(dbm)), strokeWidth = 1f)
            drawText(measurer, "$dbm", Offset(0f, yOf(dbm) - 6.dp.toPx()), labelStyle)
        }
        drawLine(grid, Offset(left, bottom), Offset(size.width, bottom), strokeWidth = 2f)

        // Channel numbers under the axis; skip a label when it would touch the previous one.
        var lastEnd = -1f
        for ((ch, f) in labelled) {
            val layout = measurer.measure(ch.toString(), labelStyle)
            val x = xOf(f.toDouble()) - layout.size.width / 2f
            if (x > lastEnd + 3f) {
                drawText(layout, topLeft = Offset(x, bottom + 3.dp.toPx()))
                lastEnd = x + layout.size.width
            }
        }

        val out = ArrayList<Shape>()
        val anySelected = selectedBssid != null && aps.any { it.bssid == selectedBssid }
        // Selected AP last, so it sits on top of the others.
        val drawOrder = sorted.filter { it.bssid != selectedBssid } + sorted.filter { it.bssid == selectedBssid }
        drawOrder.forEach { ap ->
            val color = pal.of(ap)
            val peak = yOf(ap.rssiDbm.value)
            val style = when {
                !anySelected -> ShapeStyle.NORMAL
                ap.bssid == selectedBssid -> ShapeStyle.SELECTED
                else -> ShapeStyle.FADED
            }
            WifiChannels.occupiedSpans(ap).forEach { span ->
                val x0 = xOf(span.lowMhz)
                val x1 = xOf(span.highMhz)
                out += Shape(ap, x0, x1, peak)
                drawTrapezoid(x0, x1, peak, bottom, color, style)
                if (ap.bssid == connectedBssid) {
                    val dotAlpha = if (style == ShapeStyle.FADED) 0.4f else 1f
                    val c = Offset((x0 + x1) / 2f, peak)
                    drawCircle(Color.Black.copy(alpha = dotAlpha), radius = 6.dp.toPx(), center = c)
                    drawCircle(color.copy(alpha = dotAlpha), radius = 4.dp.toPx(), center = c)
                }
            }
        }
        // Names: the selected one always, then strongest first; a name is skipped when it would cover one already drawn.
        val taken = ArrayList<androidx.compose.ui.geometry.Rect>()
        val labelOrder = sorted.asReversed().let { r -> r.filter { it.bssid == selectedBssid } + r.filter { it.bssid != selectedBssid } }
        labelOrder.forEach { ap ->
            val first = WifiChannels.occupiedSpans(ap).first()
            val name = measurer.measure(ssidOf(ap), nameStyle.copy(color = pal.of(ap)))
            val cx = (xOf(first.lowMhz) + xOf(first.highMhz)) / 2f
            val tl = Offset((cx - name.size.width / 2f).coerceIn(left, size.width - name.size.width), (yOf(ap.rssiDbm.value) - name.size.height - 2f).coerceAtLeast(0f))
            val r = androidx.compose.ui.geometry.Rect(tl, androidx.compose.ui.geometry.Size(name.size.width.toFloat(), name.size.height.toFloat()))
            if (taken.none { it.overlaps(r) }) {
                taken += r
                val faded = anySelected && ap.bssid != selectedBssid
                drawRect(Color(0xCC000000), tl, r.size, alpha = if (faded) 0.4f else 1f)
                drawText(name, topLeft = tl, alpha = if (faded) 0.35f else 1f)
            }
        }
        shapes.value = out
    }
}

private enum class ShapeStyle { NORMAL, SELECTED, FADED }

private fun DrawScope.drawTrapezoid(x0: Float, x1: Float, topY: Float, bottomY: Float, color: Color, style: ShapeStyle) {
    val inset = ((x1 - x0) * 0.08f).coerceAtMost(14f)
    val path = Path().apply {
        moveTo(x0, bottomY)
        lineTo(x0 + inset, topY)
        lineTo(x1 - inset, topY)
        lineTo(x1, bottomY)
        close()
    }
    val (fill, stroke, width) = when (style) {
        ShapeStyle.NORMAL -> Triple(0.30f, 1f, 2.5f)
        ShapeStyle.SELECTED -> Triple(0.65f, 1f, 5f)
        ShapeStyle.FADED -> Triple(0.06f, 0.25f, 1.5f)
    }
    drawPath(path, color.copy(alpha = fill))
    drawPath(path, color.copy(alpha = stroke), style = Stroke(width = width, join = StrokeJoin.Round))
}

@Composable
private fun Congestion(band: WifiBand, present: List<WifiApReading>, watched: Set<String>, widthMhz: Int, onWidth: (Int) -> Unit) {
    val effectiveWidth = if (band == WifiBand.GHZ_2_4) 20 else widthMhz
    val inBand = present.filter { WifiChannels.bandOf(freqInt(it)) == band }
    val scores = Congestion.score(inBand, Congestion.candidates(band, effectiveWidth), watched)
    val top = Congestion.rank(scores).take(3)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Best channel", style = MaterialTheme.typography.titleLarge)
            Text(
                "The channel to set on your own router: least overlap with the other networks. Based on what this phone sees here.",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (band != WifiBand.GHZ_2_4) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(20, 40, 80, 160).forEach { w ->
                        FilterChip(selected = effectiveWidth == w, onClick = { onWidth(w) }, label = { Text("$w MHz") })
                    }
                }
            }
            if (watched.isNotEmpty()) {
                Text("Starred networks are treated as yours and left out.", style = MaterialTheme.typography.labelLarge)
            }
            if (inBand.isEmpty()) {
                Text("No ${band.label} networks seen in the latest scan, so every channel is free here.", style = MaterialTheme.typography.bodyLarge)
            }
            top.forEachIndexed { i, s -> Text("${i + 1}. ${scoreText(s)}", style = MaterialTheme.typography.bodyLarge) }
            // On 2.4 GHz the three candidates (1, 6, 11) are already listed above: no button.
            if (scores.size > top.size) {
                var showAll by rememberSaveable { mutableStateOf(false) }
                androidx.compose.material3.TextButton(onClick = { showAll = !showAll }) {
                    Text(if (showAll) "Hide all channels" else "Show all ${scores.size} channels")
                }
                if (showAll) scores.forEach { s -> ScoreBar(s) }
            }
            Text(
                "Interference from things that are not Wi-Fi is invisible to the phone. Use the tinySA for that.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun scoreText(s: ChannelScore): String {
    val c = s.candidate
    val dfs = if (c.dfs) " (DFS)" else ""
    val level = s.interferenceDbm?.let { String.format(Locale.ROOT, "%.1f dBm", it) } ?: "no APs seen"
    return "ch ${c.channel} · ${c.widthMhz} MHz$dfs · $level · ${Plural.of(s.apCount, "AP")}"
}

@Composable
private fun ScoreBar(s: ChannelScore) {
    val frac = s.interferenceDbm?.let { rssiFraction(it.toInt()) }?.coerceAtLeast(0.03f) ?: 0.0f
    Column {
        Text(scoreText(s), style = MaterialTheme.typography.labelMedium)
        Box(Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(frac).height(6.dp).background(MaterialTheme.colorScheme.primary))
        }
    }
}

// ---------- Connected ----------

@Composable
private fun ConnectedTab(state: WifiUiState, nowNs: Long, caps: WifiPhoneCaps?) {
    val link: WifiLinkReading? = state.link
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (link == null) {
            Text(
                "Not connected to a Wi-Fi network.",
                style = MaterialTheme.typography.bodyLarge,
            )
            PhoneCapsCard(caps)
            return@Column
        }
        val match = state.aps.map { it.latest }.firstOrNull { it.bssid == link.bssid }
        val f = link.freqMhz?.value?.toInt()
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(link.ssid ?: HIDDEN, style = MaterialTheme.typography.titleLarge)
                // The link is read every second, so an age of 0 s says nothing; say "live" or how stale it is.
                val ageS = state.linkElapsedNs?.let { ((nowNs - it) / 1_000_000_000L).coerceAtLeast(0) }
                val live = ageS != null && ageS <= 3
                Text(
                    link.rssiDbm.label(),
                    style = MaterialTheme.typography.displayMedium,
                    color = if (live) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
                if (ageS != null) {
                    Text(
                        if (live) "Live · updated every second" else "Not current · last read $ageS s ago",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (live) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
                RssiSparkline(state.linkHistory, nowNs, MaterialTheme.colorScheme.primary, 120_000_000_000L)
                Text("2 min", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ValueRow("BSSID", link.bssid ?: MISSING)
                ValueRow("Band", f?.let { WifiChannels.bandOf(it)?.label } ?: MISSING)
                ValueRow("Channel", f?.let { WifiChannels.channelOf(it)?.toString() } ?: MISSING)
                ValueRow("Frequency", link.freqMhz.label())
                match?.let {
                    ValueRow("Width", WifiChannels.widthMhz(it.channelWidthCode)?.let { w -> "$w MHz" } ?: MISSING)
                    ValueRow("Security", securityText(it))
                }
                ValueRow("Standard", wifiStandardLabel(link.standardCode))
                ValueRow("Link speed", link.linkSpeedMbps.mbps())
                ValueRow("TX speed", link.txLinkSpeedMbps.mbps())
                ValueRow("RX speed", link.rxLinkSpeedMbps.mbps())
                ValueRow("Max TX speed", link.maxTxSpeedMbps.mbps())
                ValueRow("Max RX speed", link.maxRxSpeedMbps.mbps())
                LinkInfoRows(link)
            }
        }
        TrafficCard(state, nowNs)
        NetworkCard(link)
        Text("Roams", style = MaterialTheme.typography.titleMedium)
        if (state.roams.isEmpty()) {
            Text("None since this screen was opened.", style = MaterialTheme.typography.bodyMedium)
        } else {
            state.roams.forEach { r ->
                Text("${r.ssid}: ${r.fromBssid} → ${r.toBssid} (${r.rssiDbm} dBm)", style = MaterialTheme.typography.bodyMedium)
            }
        }
        PhoneCapsCard(caps)
    }
}

private fun Int?.mbps() = this?.let { "$it Mbps" } ?: MISSING
