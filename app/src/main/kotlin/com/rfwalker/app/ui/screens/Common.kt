package com.rfwalker.app.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.rfwalker.core.format.ValueText
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.permissions.Feature
import com.rfwalker.app.permissions.PermissionGate
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.format.staleAgeLabel
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.Reading
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceOwner
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.units.Db
import com.rfwalker.core.units.DbHz
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import kotlinx.coroutines.delay
import java.util.Locale

// Units are always shown. A missing value is the dash, never a guess.
fun Dbm?.label(): String = this?.let { "${it.value} dBm" } ?: MISSING
fun Db?.label(): String = this?.let { String.format(Locale.ROOT, "%.1f dB", it.value) } ?: MISSING
fun Mhz?.label(): String = this?.let { String.format(Locale.ROOT, "%.1f MHz", it.value) } ?: MISSING
fun DbHz?.label(): String = this?.let { String.format(Locale.ROOT, "%.0f dB-Hz", it.value) } ?: MISSING

/** Holds [source] while this screen is visible, and releases it when the screen leaves. */
@Composable
fun HoldSource(source: RadioSource<*>, ownerName: String) {
    val owner = remember(ownerName) { SourceOwner(ownerName) }
    LifecycleStartEffect(source, owner) {
        source.start(owner)
        onStopOrDispose { source.stop(owner) }
    }
}

/** Latest batch from [source], or null when none has arrived since it was started. */
@Composable
fun <T : Reading> latestBatch(source: RadioSource<T>): State<ReadingBatch<T>?> =
    source.readings.collectAsStateWithLifecycle(initialValue = source.readings.replayCache.lastOrNull())

/** "12 s ago" once a batch is older than 5 s, otherwise null. Re-evaluated every second. */
@Composable
fun ageLabel(batch: ReadingBatch<*>?): String? {
    val nowMs by produceState(SystemClock.elapsedRealtimeNanos() / 1_000_000L) {
        while (true) {
            value = SystemClock.elapsedRealtimeNanos() / 1_000_000L
            delay(1000)
        }
    }
    batch ?: return null
    return staleAgeLabel(nowMs - batch.elapsedNs / 1_000_000L)
}

/** Explains why there is no data, or says nothing while the source is running. */
@Composable
fun StatusBanner(status: SourceStatus, radioName: String) {
    val text: String? = when (status) {
        SourceStatus.Running -> null
        SourceStatus.Idle -> "Waiting for data…"
        is SourceStatus.Throttled -> "Throttled by Android. Next scan allowed shortly."
        is SourceStatus.MissingPermission -> "Missing permission: ${status.permissions.joinToString()}"
        is SourceStatus.Disabled -> when (status.reason) {
            DisabledReason.RADIO_OFF -> "$radioName is turned off."
            DisabledReason.LOCATION_OFF -> "Location is turned off."
            DisabledReason.NO_SIM -> "No SIM card."
            DisabledReason.AIRPLANE_MODE -> "Airplane mode is on."
            DisabledReason.NOT_SUPPORTED -> "$radioName is not supported on this device."
        }
        is SourceStatus.Error -> "Error: ${status.message}"
    }
    if (text != null) {
        Card(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) { Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

/**
 * Label on the left, value on the right. The value takes what it needs up to 60% of the row (then wraps, right
 * aligned); the label gets the rest and wraps too, so the two never run into each other. A long value made of
 * " · " parts is shown one part per line ([ValueText.stacked]). Label and value share their first baseline.
 */
@Composable
fun ValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    val gap = 12.dp
    Layout(
        content = {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(ValueText.stacked(value), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End)
        },
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) { measurables, c ->
        val width = if (c.hasBoundedWidth) c.maxWidth else 1080
        val g = gap.roundToPx()
        val v = measurables[1].measure(Constraints(maxWidth = ((width - g) * 0.6f).toInt().coerceAtLeast(0)))
        val l = measurables[0].measure(Constraints(maxWidth = (width - g - v.width).coerceAtLeast(0)))
        val lBase = l[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: 0
        val vBase = v[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: 0
        val base = maxOf(lBase, vBase)
        val lY = base - lBase
        val vY = base - vBase
        layout(width, maxOf(lY + l.height, vY + v.height)) {
            l.place(0, lY)
            v.place(width - v.width, vY)
        }
    }
}

@Composable
fun AgeText(age: String?) {
    if (age != null) Text(age, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
}

/**
 * Demo data is fake and needs no radio permissions, so demo mode skips the gate. Real mode asks
 * just in time, and the source is only held inside [content], after permissions are granted.
 */
@Composable
fun Gate(demoMode: Boolean, feature: Feature, content: @Composable () -> Unit) {
    if (demoMode) content() else PermissionGate(feature, content)
}
