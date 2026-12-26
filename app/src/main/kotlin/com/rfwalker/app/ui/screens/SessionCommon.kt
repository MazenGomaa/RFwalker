package com.rfwalker.app.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.format.Plural
import com.rfwalker.core.survey.GapStats
import com.rfwalker.core.survey.SurveyMetric
import com.rfwalker.core.survey.Timeline
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shared by the Survey list, the session screen and Compare. */

private val DATE_TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

internal fun startText(wallMs: Long): String = DATE_TIME.format(Instant.ofEpochMilli(wallMs).atZone(ZoneId.systemDefault()))

/** "1:05" or "2:03:07" from a second count. */
internal fun clockText(totalS: Long): String {
    val t = totalS.coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%d:%02d", m, sec)
}

/** Recorded time without the [paused] ranges, "1:05" or "2:03:07"; "—" while the session is still open. */
internal fun durationText(s: SessionEntity, paused: List<LongRange>): String {
    val end = s.endElapsedNs ?: return MISSING
    return clockText(Timeline.recordedNs(s.startElapsedNs, end, paused) / 1_000_000_000L)
}

/** "450 measurements · longest gap 4.1 s · typical 2.0 s" (real platform measurements; paused time excluded). */
internal fun gapText(g: GapStats): String = listOfNotNull(
    Plural.of(g.samples, "measurement"),
    g.maxGapS?.let { String.format(Locale.ROOT, "longest gap %.1f s", it) },
    g.medianIntervalS?.let { String.format(Locale.ROOT, "typical %.1f s", it) },
).joinToString(" · ")

internal fun kindLabel(kind: String) = when (kind) { "TIMED" -> "Timed"; "LOG" -> "Log"; else -> kind }

/** A metric code as the UI names it ("LTE RSRP", "GNSS top-4 C/N0"); unknown codes as stored. */
internal fun metricLabel(code: String): String = when (SurveyMetric.fromCode(code)) {
    SurveyMetric.NR_SS_RSRP -> "NR SS-RSRP"
    SurveyMetric.NR_SS_RSRQ -> "NR SS-RSRQ"
    SurveyMetric.NR_SS_SINR -> "NR SS-SINR"
    SurveyMetric.LTE_RSRP -> "LTE RSRP"
    SurveyMetric.LTE_RSRQ -> "LTE RSRQ"
    SurveyMetric.LTE_SINR -> "LTE SINR"
    SurveyMetric.UMTS_RSCP -> "WCDMA RSCP"
    SurveyMetric.UMTS_ECNO -> "WCDMA Ec/No"
    SurveyMetric.GSM_RSSI -> "GSM RSSI"
    SurveyMetric.WIFI_RSSI, SurveyMetric.BLE_RSSI -> "RSSI"
    SurveyMetric.GNSS_TOP4_CN0 -> "Top-4 C/N0"
    SurveyMetric.GNSS_USED -> "Satellites used"
    null -> code
}

/** "−90.5 dBm"-style value with one decimal (ASCII minus, like the rest of the app). */
internal fun valueText(v: Double?, unit: String): String =
    v?.let { String.format(Locale.ROOT, "%.1f", it) + if (unit.isEmpty()) "" else " $unit" } ?: MISSING

@Composable
internal fun StateChip(text: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun KindChip(kind: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(kindLabel(kind), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun TextDialog(title: String, initial: String, singleLine: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = singleLine,
                minLines = if (singleLine) 1 else 3, modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = !singleLine || text.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
