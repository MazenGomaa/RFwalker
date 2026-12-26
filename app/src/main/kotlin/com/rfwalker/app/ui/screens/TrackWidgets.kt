package com.rfwalker.app.ui.screens

import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.app.settings.LocalThresholds
import com.rfwalker.app.ui.theme.Plex
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rfwalker.core.ble.BleQuality
import com.rfwalker.core.ble.RssiSample
import com.rfwalker.core.cellular.MetricKind
import com.rfwalker.core.cellular.MetricValue
import com.rfwalker.core.gnss.GnssQuality
import com.rfwalker.core.model.Rat
import com.rfwalker.core.track.TrackSample
import com.rfwalker.core.track.TrackTarget
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Opens the shared Track screen. AppRoot provides it around the NavHost, so a Track button anywhere in a radio tab
 * can use it without threading a callback through every page.
 */
val LocalOpenTrack = staticCompositionLocalOf<(TrackTarget) -> Unit> { {} }

/** Short beeps on the media stream, one per [intervalMs]; silent and released when [on] is false. */
@Composable
internal fun Beeper(on: Boolean, intervalMs: Long) {
    val latest by rememberUpdatedState(intervalMs)
    if (!on) return
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull() }
    DisposableEffect(tone) { onDispose { tone?.release() } }
    LaunchedEffect(tone) {
        if (tone == null) return@LaunchedEffect
        while (true) {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
            delay(latest)
        }
    }
}

private const val GRAPH_SPAN_NS = 120 * NS
private fun Thresholds.edges() = listOf(excellent, good, fair)

/** Bluetooth RSSI graph (Connect page): 2 minutes, −105…−30 dBm, BLE class edges. */
@Composable
internal fun RssiGraph(samples: List<RssiSample>, nowNs: Long, modifier: Modifier) =
    ValueGraph(
        samples.map { TrackSample(it.elapsedNs, it.rawDbm.toDouble(), it.smoothedDbm) }, nowNs, -105.0..-30.0,
        LocalThresholds.current[ThresholdKey.BLE_RSSI].edges(), modifier,
    )

/**
 * Two minutes of smoothed line + raw dots. [range] is the y axis (bottom..top), its two ends labelled; [edges] are the
 * quality class edges, drawn dashed with their values (an edge label too close to an end label is left out).
 */
@Composable
internal fun ValueGraph(
    samples: List<TrackSample>, nowNs: Long, range: ClosedFloatingPointRange<Double>, edges: List<Double>, modifier: Modifier,
) {
    val axis = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontFamily = Plex, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val top = range.endInclusive
    val bottom = range.start
    Canvas(modifier) {
        val left = 34.dp.toPx()
        val w = size.width - left
        fun x(ns: Long) = left + (w * (1 - (nowNs - ns).toFloat() / GRAPH_SPAN_NS)).coerceIn(0f, w)
        fun y(v: Double) = (size.height * ((top - v) / (top - bottom))).toFloat().coerceIn(0f, size.height)
        val labelH = measurer.measure("0", labelStyle).size.height.toFloat()
        // Axis ends: top label just below the top edge, bottom label just above the bottom line.
        drawText(measurer.measure("${top.roundToInt()}", labelStyle), topLeft = Offset(0f, 0f))
        drawText(measurer.measure("${bottom.roundToInt()}", labelStyle), topLeft = Offset(0f, size.height - labelH))
        for (edge in edges) {
            if (edge !in bottom..top) continue
            drawLine(axis, Offset(left, y(edge)), Offset(size.width, y(edge)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            val ly = y(edge) - labelH / 2f
            if (ly < labelH || ly > size.height - 2 * labelH) continue
            drawText(measurer.measure("${edge.roundToInt()}", labelStyle), topLeft = Offset(0f, ly))
        }
        drawLine(axis, Offset(left, size.height), Offset(size.width, size.height), 1.dp.toPx())
        val visible = samples.filter { nowNs - it.tNs <= GRAPH_SPAN_NS }
        visible.forEach { drawCircle(dot.copy(alpha = 0.5f), 1.6.dp.toPx(), Offset(x(it.tNs), y(it.raw))) }
        if (visible.size >= 2) {
            val p = Path()
            visible.forEachIndexed { i, s -> if (i == 0) p.moveTo(x(s.tNs), y(s.smoothed)) else p.lineTo(x(s.tNs), y(s.smoothed)) }
            drawPath(p, line, style = Stroke(2.dp.toPx()))
        }
        val t0 = measurer.measure("−2 min", labelStyle)
        drawText(t0, topLeft = Offset(left, size.height - t0.size.height))
    }
}

@Composable
internal fun GraphKey() {
    val line = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.onSurfaceVariant
    val axis = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        KeyItem("smoothed") { drawLine(line, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx()) }
        KeyItem("raw") { drawCircle(dot.copy(alpha = 0.6f), 2.dp.toPx(), center) }
        KeyItem("class edges") {
            drawLine(axis, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        }
    }
}

@Composable
private fun KeyItem(label: String, draw: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.width(18.dp).height(10.dp)) { Canvas(Modifier.size(18.dp, 10.dp), onDraw = draw) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The cell metric a Track target shows (its RAT's primary metric). */
internal fun cellMetricKind(rat: Rat): MetricKind = when (rat) {
    Rat.NR -> MetricKind.NR_RSRP
    Rat.LTE -> MetricKind.RSRP
    Rat.UMTS -> MetricKind.RSCP
    Rat.GSM -> MetricKind.GSM_RSSI
}

/** Quality word and colour of a value, by the same classes the radio's own screen uses. */
internal fun trackQuality(t: TrackTarget, v: Double, set: ThresholdSet): Pair<String, Color> = when (t) {
    is TrackTarget.Ble -> BleQuality.of(v, set[ThresholdKey.BLE_RSSI]).let { it.label to bleQualityColor(it) }
    // Wi-Fi RSSI is a whole dBm; rounding keeps a smoothed −67.4 in the same class as the reading −67.
    is TrackTarget.WifiAp -> set[ThresholdKey.WIFI_RSSI].classify(v.roundToInt().toDouble()).let { it.label() to it.color() }
    is TrackTarget.Cell -> set.quality().classify(MetricValue(cellMetricKind(t.rat), v)).let { it.label() to it.color() }
    is TrackTarget.GnssSat -> GnssQuality.of(v, set[ThresholdKey.GNSS_CN0]).let { it.label to gnssQualityColor(it) }
}

/** Class edges for the graph, same classes as [trackQuality]. */
internal fun trackEdges(t: TrackTarget, set: ThresholdSet): List<Double> = when (t) {
    is TrackTarget.Ble -> set[ThresholdKey.BLE_RSSI].edges()
    is TrackTarget.WifiAp -> set[ThresholdKey.WIFI_RSSI].edges()
    is TrackTarget.Cell -> set[ThresholdKey.of(cellMetricKind(t.rat))].edges()
    is TrackTarget.GnssSat -> set[ThresholdKey.GNSS_CN0].edges()
}
