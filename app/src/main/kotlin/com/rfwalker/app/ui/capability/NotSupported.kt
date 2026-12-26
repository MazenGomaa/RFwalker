package com.rfwalker.app.ui.capability

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.FeatureGate
import com.rfwalker.core.capability.FeatureState

/** This run's capability gate, with demo mode applied (demo: nothing cut). Provided by `AppRoot`. */
val LocalFeatureGate = staticCompositionLocalOf { FeatureGate.ALL_ON }

/** Opens Settings > Phone capabilities. Provided by `AppRoot`; a no-op outside it (previews, tests). */
val LocalOpenCapabilities = staticCompositionLocalOf<() -> Unit> { {} }

/** Card shown in place of a page or control the capability check cut: what was cut, why, and where to change it. */
@Composable
fun NotSupported(
    f: Feature,
    gate: FeatureGate,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit = LocalOpenCapabilities.current,
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(cutHeadline(f, gate), style = MaterialTheme.typography.titleMedium)
            Text(
                gate.why(f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onOpen) { Text("Phone capabilities") }
        }
    }
}

/** "turned off by you" for an Off override, else "not supported on this phone" (a cut or a cut parent). */
fun cutHeadline(f: Feature, gate: FeatureGate): String =
    if (gate.state(f) == FeatureState.FORCED_OFF) "${f.title}: turned off by you"
    else "${f.title}: not supported on this phone"

/** One line in place of a small control (a switch, a chip) the capability check cut. */
@Composable
fun NotSupportedLine(f: Feature, gate: FeatureGate, modifier: Modifier = Modifier) {
    Text(
        "${cutHeadline(f, gate)} (${gate.why(f)}). Change it in Settings > Phone capabilities.",
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
