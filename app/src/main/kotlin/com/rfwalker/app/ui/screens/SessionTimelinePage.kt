package com.rfwalker.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.data.SessionDetail
import com.rfwalker.app.ui.theme.Plex
import com.rfwalker.core.model.Rat
import com.rfwalker.core.survey.EventType
import com.rfwalker.core.survey.SettingsSnapshot
import com.rfwalker.core.survey.TargetKey
import com.rfwalker.core.survey.TimePoint
import com.rfwalker.core.survey.TimelineSeries
import com.rfwalker.core.survey.TimelineViewport
import kotlin.math.ceil
import kotlin.math.floor

private const val TL_NS = 1_000_000_000L
private const val FOCUS_SPAN_NS = 60 * TL_NS

internal val SIM1_COLOR = Color(0xFF42A5F5)
internal val SIM2_COLOR = Color(0xFFFFA726)
internal val WIFI_COLOR = Color(0xFF66BB6A)
private val NO_SERVICE_COLOR = Color(0xFFEF5350)

internal fun ratColor(rat: Rat): Color = when (rat) {
    Rat.NR -> Color(0xFFAB47BC)
    Rat.LTE -> Color(0xFF26A69A)
    Rat.UMTS -> Color(0xFFFFCA28)
    Rat.GSM -> Color(0xFF8D6E63)
}

internal fun ratName(rat: Rat?): String = when (rat) {
    Rat.NR -> "5G"
    Rat.LTE -> "4G"
    Rat.UMTS -> "3G"
    Rat.GSM -> "2G"
    null -> "no service"
}

/** Starred Bluetooth lines, in address order (rarely more than a few). */
private val BLE_COLORS = listOf(Color(0xFF7E57C2), Color(0xFFEC407A), Color(0xFF26C6DA), Color(0xFFD4E157))

private fun seriesColor(key: String, detail: SessionDetail) = when (key) {
    TargetKey.CellSim(1).text -> SIM1_COLOR
    TargetKey.CellSim(2).text -> SIM2_COLOR
    TargetKey.WifiConnected.text -> WIFI_COLOR
    else -> {
        val i = detail.series.map { it.targetKey }.filter { TargetKey.parse(it) is TargetKey.Ble }.indexOf(key).coerceAtLeast(0)
        BLE_COLORS[i % BLE_COLORS.size]
    }
}

/** Chip / pick name; a starred device shows the name saved with its star, else the last 5 address characters. */
private fun seriesName(key: String, detail: SessionDetail): String = when (val k = TargetKey.parse(key)) {
    TargetKey.CellSim(1) -> "SIM 1"
    TargetKey.CellSim(2) -> "SIM 2"
    is TargetKey.Ble -> "BT " + (SettingsSnapshot.starredBleName(detail.session.settingsSnapshotJson, k.address) ?: "…" + k.address.takeLast(5))
    else -> "Wi-Fi"
}

/** m:ss of [ns] after the session start. */
internal fun sinceStart(ns: Long, startNs: Long): String = clockText((ns - startNs) / TL_NS)

private val EVENT_GLYPHS = mapOf(
    EventType.HANDOVER to "▲", EventType.MODE_CHANGE to "◆",
    EventType.SERVICE_LOST to "✕", EventType.SERVICE_REGAINED to "○",
)

/**
 * Timeline page: primary values of SIM1, SIM2, the connected Wi-Fi and starred Bluetooth devices over time; each segment is its own line, so
 * gaps, pauses and RAT changes stay visible. RAT band per SIM, event lane, markers. Pinch to zoom, drag to pan,
 * double-tap to reset, tap a point for its value.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SessionTimelinePage(detail: SessionDetail, markers: List<MarkerEntity>, focusNs: Long?, onFocusUsed: () -> Unit) {
    val start = detail.session.startElapsedNs
    val lastData = listOfNotNull(
        detail.series.flatMap { it.segments.flatten() }.maxOfOrNull { it.tNs },
        detail.ratSpans.values.flatten().maxOfOrNull { it.endNs },
        detail.events.maxOfOrNull { it.elapsedNs },
    ).maxOrNull()
    val end = maxOf(detail.session.endElapsedNs ?: lastData ?: start, lastData ?: start, start + TL_NS)
    val bounds = start..end
    val full = TimelineViewport(start, end)
    var viewport by remember(detail.session.id, end) { mutableStateOf(full) }
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    var picked by remember { mutableStateOf<Pair<String, TimePoint>?>(null) }

    LaunchedEffect(focusNs) {
        val f = focusNs ?: return@LaunchedEffect
        // 60 s, but never more than a quarter of the session (else a short session would not visibly zoom).
        val span = minOf(FOCUS_SPAN_NS, maxOf(TimelineViewport.MIN_SPAN_NS, (end - start) / 4), end - start)
        viewport = TimelineViewport(f - span / 2, f - span / 2 + span).pan(0.0, bounds)
        onFocusUsed()
    }

    val any = detail.series.any { s -> s.segments.any { it.isNotEmpty() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!any) {
            Text("No signal values in this session.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                detail.series.forEach { s ->
                    FilterChip(
                        selected = s.targetKey !in hidden,
                        onClick = { hidden = if (s.targetKey in hidden) hidden - s.targetKey else hidden + s.targetKey },
                        label = { Text(seriesName(s.targetKey, detail)) },
                        leadingIcon = { Box(Modifier.size(12.dp)) { Canvas(Modifier.fillMaxSize()) { drawCircle(seriesColor(s.targetKey, detail)) } } },
                    )
                }
                if (viewport != full) TextButton(onClick = { viewport = full }) { Text("Reset zoom") }
            }
        }
        TimelineChart(detail, markers, viewport, hidden, start,
            onTransform = { focus, zoom, panFraction -> viewport = viewport.zoom(zoom.toDouble(), focus.toDouble(), bounds).pan(panFraction.toDouble(), bounds) },
            onReset = { viewport = full },
            onPick = { picked = it },
        )
        Text(
            picked?.let { (key, p) ->
                val kind = when {
                    key == TargetKey.WifiConnected.text -> "Wi-Fi"
                    TargetKey.parse(key) is TargetKey.Ble -> "Bluetooth"
                    else -> ratName(p.rat)
                }
                "${seriesName(key, detail)} · ${valueText(p.value, "dBm")} · $kind · ${sinceStart(p.tNs, start)}"
            } ?: "Tap a point for its value. Pinch to zoom, drag to move, double-tap to reset.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TimelineKey(detail)
    }
}

/** Top and bottom of the value axis (dBm): the visible points rounded out to 10 dB, at least 20 dB apart. */
private fun yRange(series: List<TimelineSeries>, vp: TimelineViewport): Pair<Double, Double> {
    var lo = Double.POSITIVE_INFINITY
    var hi = Double.NEGATIVE_INFINITY
    series.forEach { s -> s.segments.forEach { seg -> seg.forEach { p ->
        if (p.tNs in vp.startNs..vp.endNs) { lo = minOf(lo, p.value); hi = maxOf(hi, p.value) }
    } } }
    if (lo > hi) return -50.0 to -120.0
    val top = ceil(hi / 10) * 10
    return top to minOf(floor(lo / 10) * 10, top - 20)
}

/** One series ready to draw: a path per segment, and a dot for a segment with a single point. */
private class SeriesLines(val color: Color, val paths: List<Path>, val dots: List<Offset>)

@Composable
private fun TimelineChart(
    detail: SessionDetail,
    markers: List<MarkerEntity>,
    vp: TimelineViewport,
    hidden: Set<String>,
    startNs: Long,
    onTransform: (focus: Float, zoom: Float, panFraction: Float) -> Unit,
    onReset: () -> Unit,
    onPick: (Pair<String, TimePoint>?) -> Unit,
) {
    // The default cache (8) is smaller than the number of labels, so every draw would measure them all again.
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val label = TextStyle(fontFamily = Plex, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val axis = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val shade = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val visibleSeries = remember(detail, hidden) { detail.series.filter { it.targetKey !in hidden } }
    val (yTop, yBottom) = remember(visibleSeries, vp) { yRange(visibleSeries, vp) }
    val sims = detail.ratSpans.keys.sorted()

    Spacer(
        Modifier.fillMaxWidth().height((220 + 18 + 14 * sims.size + 16).dp)
            .pointerInput(vp) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val left = 36.dp.toPx()
                    val w = size.width - left
                    onTransform(((centroid.x - left) / w).coerceIn(0f, 1f), zoom, -pan.x / w)
                }
            }
            .pointerInput(vp, hidden) {
                detectTapGestures(
                    onDoubleTap = { onReset() },
                    onTap = { tap ->
                        val left = 36.dp.toPx()
                        val w = size.width - left
                        val plotH = 220.dp.toPx()
                        fun x(t: Long) = left + w * ((t - vp.startNs).toFloat() / vp.spanNs)
                        fun y(v: Double) = (plotH * ((yTop - v) / (yTop - yBottom))).toFloat()
                        val best = visibleSeries.flatMap { s -> s.segments.flatten().map { s.targetKey to it } }
                            .filter { it.second.tNs in vp.startNs..vp.endNs }
                            .minByOrNull { (_, p) -> (Offset(x(p.tNs), y(p.value)) - tap).getDistance() }
                        val near = best?.takeIf { (_, p) -> (Offset(x(p.tNs), y(p.value)) - tap).getDistance() <= 24.dp.toPx() }
                        onPick(near)
                    },
                )
            }
            .drawWithCache {
                val left = 36.dp.toPx()
                val w = size.width - left
                val plotH = 220.dp.toPx()
                fun x(t: Long) = left + w * ((t - vp.startNs).toFloat() / vp.spanNs)
                fun y(v: Double) = (plotH * ((yTop - v) / (yTop - yBottom))).toFloat()
                fun clipX(t: Long) = x(t).coerceIn(left, size.width)

                // Built once per series, viewport and size; a redraw for any other reason reuses them.
                val lines = visibleSeries.map { s ->
                    SeriesLines(
                        seriesColor(s.targetKey, detail),
                        paths = s.segments.filter { it.size > 1 }.map { seg ->
                            Path().apply { seg.forEachIndexed { i, pt -> if (i == 0) moveTo(x(pt.tNs), y(pt.value)) else lineTo(x(pt.tNs), y(pt.value)) } }
                        },
                        dots = s.segments.filter { it.size == 1 }.map { Offset(x(it[0].tNs), y(it[0].value)) },
                    )
                }
                onDrawBehind {
                    // Grid every 10 dB.
                    var g = yTop
                    while (g >= yBottom) {
                        drawLine(axis, Offset(left, y(g)), Offset(size.width, y(g)), 1f)
                        val t = measurer.measure(g.toInt().toString(), label)
                        drawText(t, topLeft = Offset(0f, y(g) - t.size.height / 2f))
                        g -= 10
                    }
                    // Paused time shaded.
                    detail.paused.forEach { r ->
                        val a = clipX(r.first); val b = clipX(minOf(r.last, vp.endNs))
                        if (b > a) drawRect(shade, Offset(a, 0f), Size(b - a, plotH))
                    }
                    // Lines: one path per segment; a lone point is a dot.
                    clipRectPlot(left, plotH) {
                        lines.forEach { l ->
                            l.paths.forEach { drawPath(it, l.color, style = Stroke(2.dp.toPx())) }
                            l.dots.forEach { drawCircle(l.color, 2.dp.toPx(), it) }
                        }
                    }
                    // Markers: dashed lines with their number.
                    markers.filter { it.elapsedNs in vp.startNs..vp.endNs }.forEach { m ->
                        val mx = x(m.elapsedNs)
                        drawLine(ink.copy(alpha = 0.7f), Offset(mx, 0f), Offset(mx, plotH), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                        drawText(measurer.measure("${m.number}", label.copy(color = ink)), topLeft = Offset(mx + 3.dp.toPx(), 0f))
                    }
                    // Event lane.
                    val laneTop = plotH + 4.dp.toPx()
                    detail.events.filter { it.type in EVENT_GLYPHS && it.elapsedNs in vp.startNs..vp.endNs }.forEach { e ->
                        val t = measurer.measure(EVENT_GLYPHS.getValue(e.type), label.copy(color = ink))
                        drawText(t, topLeft = Offset(x(e.elapsedNs) - t.size.width / 2f, laneTop))
                    }
                    // RAT band per SIM.
                    var bandTop = plotH + 18.dp.toPx()
                    sims.forEach { sim ->
                        val t = measurer.measure("SIM$sim", label)
                        drawText(t, topLeft = Offset(0f, bandTop))
                        detail.ratSpans.getValue(sim).forEach { span ->
                            val a = clipX(span.startNs); val b = clipX(span.endNs)
                            if (b > a) drawRect(span.rat?.let(::ratColor) ?: NO_SERVICE_COLOR, Offset(a, bandTop + 2.dp.toPx()), Size(b - a, 8.dp.toPx()))
                        }
                        bandTop += 14.dp.toPx()
                    }
                    // Time labels: start, middle, end of the view.
                    listOf(vp.startNs, vp.startNs + vp.spanNs / 2, vp.endNs).forEachIndexed { i, tNs ->
                        val t = measurer.measure(sinceStart(tNs, startNs), label)
                        val tx = when (i) { 0 -> left; 1 -> left + w / 2 - t.size.width / 2f; else -> size.width - t.size.width }
                        drawText(t, topLeft = Offset(tx, bandTop))
                    }
                }
            },
    )
}

private inline fun DrawScope.clipRectPlot(left: Float, plotH: Float, block: DrawScope.() -> Unit) =
    drawContext.canvas.let {
        it.save()
        it.clipRect(left, 0f, size.width, plotH)
        block()
        it.restore()
    }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TimelineKey(detail: SessionDetail) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelSmall
    if (detail.ratSpans.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            (Rat.entries.reversed().map { ratName(it) to ratColor(it) } + ("no service" to NO_SERVICE_COLOR)).forEach { (name, c) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Canvas(Modifier.size(14.dp, 8.dp)) { drawRect(c) }
                    Text(name, style = style, color = ink)
                }
            }
        }
    }
    Text("▲ handover · ◆ mode change · ✕ service lost · ○ regained · shaded = paused · dashed = marker", style = style, color = ink)
}
