package com.rfwalker.app.ui.capability

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rfwalker.core.capability.Area
import com.rfwalker.core.capability.AreaSummary
import com.rfwalker.core.capability.SegmentState

private val SEG_W = 14.dp
private val SEG_H = 18.dp
private val SEG_GAP = 3.dp
private val SEG_CORNER = 2.dp
private val SEG_STROKE = 1.5.dp

/**
 * The signal-bar strip (design 2026-12-03 section 4.2): one line per area, one segment per feature. Filled = has it,
 * hollow = not on this phone, dashed = can't tell, faint = still checking. Tapping a line calls [onArea].
 */
@Composable
fun CapabilityStrip(summaries: List<AreaSummary>, onArea: (Area) -> Unit) {
    val context = LocalContext.current
    val animate = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
    val maxSegments = summaries.maxOfOrNull { it.segments.size } ?: 0
    Column {
        summaries.forEach { s -> StripLine(s, maxSegments, animate, onArea) }
    }
}

@Composable
private fun StripLine(s: AreaSummary, maxSegments: Int, animate: Boolean, onArea: (Area) -> Unit) {
    val settled = s.segments.none { it == SegmentState.PENDING }
    // Segments turn from faint to their state left to right once the area's answers are in (real progress only).
    val reveal by animateFloatAsState(
        targetValue = if (settled) 1f else 0f,
        animationSpec = tween(if (animate) 200 else 0),
        label = "strip-${s.area.name}",
    )
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clickable { onArea(s.area) }
            .semantics(mergeDescendants = true) { contentDescription = spokenLine(s) }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.area.title, Modifier.width(84.dp), style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.size(SEG_W * maxSegments + SEG_GAP * (maxSegments - 1).coerceAtLeast(0), SEG_H)) {
            val w = SEG_W.toPx()
            val h = SEG_H.toPx()
            val gap = SEG_GAP.toPx()
            val stroke = SEG_STROKE.toPx()
            val corner = CornerRadius(SEG_CORNER.toPx())
            val n = s.segments.size
            s.segments.forEachIndexed { i, state ->
                val shown = if (reveal >= (i + 1f) / n) state else SegmentState.PENDING
                val x = i * (w + gap)
                // Strokes are drawn inside the segment box so filled and hollow segments are the same size.
                val inset = stroke / 2
                val strokeTopLeft = Offset(x + inset, inset)
                val strokeSize = Size(w - stroke, h - stroke)
                when (shown) {
                    SegmentState.HAS ->
                        drawRoundRect(colors.primary, Offset(x, 0f), Size(w, h), corner)
                    SegmentState.MISSING ->
                        drawRoundRect(colors.onSurfaceVariant, strokeTopLeft, strokeSize, corner, Stroke(stroke))
                    SegmentState.UNKNOWN -> drawRoundRect(
                        colors.onSurfaceVariant, strokeTopLeft, strokeSize, corner,
                        Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))),
                    )
                    SegmentState.PENDING -> drawRoundRect(
                        colors.onSurfaceVariant.copy(alpha = 0.3f), strokeTopLeft, strokeSize, corner, Stroke(stroke),
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(s.countText, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

/** TalkBack line: "Wi-Fi: 4 of 6 supported", "Bluetooth: 3 of 7 supported, 4 need Bluetooth on". */
private fun spokenLine(s: AreaSummary): String {
    val text = s.countText
    if (text == "checking…") return "${s.area.title}: checking"
    val comma = text.indexOf(", ")
    return if (comma < 0) "${s.area.title}: $text supported"
    else "${s.area.title}: ${text.substring(0, comma)} supported${text.substring(comma)}"
}
