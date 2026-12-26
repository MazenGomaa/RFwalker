package com.rfwalker.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_EVERY_MS = 80L

/** − value + with long-press repeat (one step on release, or after 400 ms every 80 ms; a scroll that starts here changes nothing). No sliders (build 23a). */
@Composable
fun Stepper(
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusEnabled: Boolean,
    plusEnabled: Boolean,
    modifier: Modifier = Modifier,
    valueLabel: String = value,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RepeatButton("−", "Decrease $valueLabel", minusEnabled, onMinus)
        Text(value, Modifier.widthIn(min = 56.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        RepeatButton("+", "Increase $valueLabel", plusEnabled, onPlus)
    }
}

@Composable
private fun RepeatButton(text: String, description: String, enabled: Boolean, onStep: () -> Unit) {
    val scope = rememberCoroutineScope()
    val step by rememberUpdatedState(onStep)
    val on by rememberUpdatedState(enabled)
    val ink = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Surface(
        shape = CircleShape,
        border = BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.outline else ink),
        modifier = Modifier
            .size(44.dp)
            .semantics {
                role = Role.Button
                contentDescription = description
                if (!enabled) disabled()
                onClick { if (on) step(); on }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    if (!on) return@detectTapGestures
                    var repeated = false
                    val repeat = scope.launch {
                        delay(REPEAT_DELAY_MS)
                        while (isActive && on) { repeated = true; step(); delay(REPEAT_EVERY_MS) }
                    }
                    val released = tryAwaitRelease()
                    repeat.cancel()
                    if (released && !repeated && on) step()
                })
            },
    ) {
        Box(contentAlignment = Alignment.Center) { Text(text, style = MaterialTheme.typography.titleLarge, color = ink) }
    }
}
