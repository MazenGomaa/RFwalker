package com.rfwalker.app.ui.screens

import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.app.settings.LocalThresholds
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.ui.BluetoothViewModel
import com.rfwalker.app.ui.BtUi
import com.rfwalker.core.ble.AdParser
import com.rfwalker.core.ble.BleQuality
import com.rfwalker.core.ble.BtExtrasRows
import com.rfwalker.core.ble.BtLabels
import com.rfwalker.core.ble.GattValues
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.GattCharReading
import com.rfwalker.core.model.GattPhase
import com.rfwalker.core.model.GattSnapshot

private const val PROP_READ = 0x02

@Composable
private fun Hint(text: String) = Text(
    text, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

// ---- Connect (GATT) ----

@Composable
internal fun ConnectPage(vm: BluetoothViewModel, ui: BtUi) {
    val target by vm.connectTarget.collectAsStateWithLifecycle()
    val g by vm.gattState.collectAsStateWithLifecycle()
    val address = target
    if (address == null) {
        Hint("Pick a device in Devices and tap Connect. The app reads its open values; nothing is written or paired.")
        return
    }
    val active = g.phase == GattPhase.CONNECTING || g.phase == GattPhase.DISCOVERING || g.phase == GattPhase.CONNECTED
    val now = maxOf(ui.nowNs, g.rssiNs ?: 0L)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        val d = ui.devices.firstOrNull { it.address == address }
        if (d != null) DeviceTitle(d, MaterialTheme.typography.titleLarge)
        Text(address, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                g.message ?: g.phase.name.lowercase(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = if (g.phase == GattPhase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (active) OutlinedButton(onClick = vm::disconnect) { Text("Disconnect") }
            else OutlinedButton(onClick = vm::connect) { Text("Reconnect") }
        }
        RssiBlock(g, now)
        g.connectedNs?.takeIf { g.phase == GattPhase.CONNECTED }?.let { ValueRow("Connected for", secondsAgo(now, it).removeSuffix(" ago")) }
        BtExtrasRows.gattHeaderRows(g).filterNot { it.first == "State" || it.first == "Connected RSSI" }.forEach { (k, v) -> ValueRow(k, v) }
        if (g.services.isNotEmpty()) {
            Text(
                "Open values are read at once. A Read tap on another value may make a device ask to pair; the app never pairs by itself.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (s in g.services) {
            BtSection(GattValues.name(s.uuid) + if (s.primary) "" else " (secondary)")
            s.characteristics.forEach { c -> CharRow(c, g.phase == GattPhase.CONNECTED) { vm.readChar(c.serviceInstance, c.instance) } }
        }
    }
}

@Composable
private fun RssiBlock(g: GattSnapshot, nowNs: Long) {
    val rssi = g.rssiDbm?.value
    // Older than 5 s (disconnected or no answer) → the last value, greyed.
    val rssiNs = g.rssiNs
    val stale = g.phase != GattPhase.CONNECTED || rssiNs == null || nowNs - rssiNs > 5 * NS
    val bleT = LocalThresholds.current[ThresholdKey.BLE_RSSI]
    val q = rssi?.let { BleQuality.of(it.toDouble(), bleT) }
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val color = if (stale || q == null) grey else bleQualityColor(q)
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        Text(rssi?.toString() ?: MISSING, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = color)
        Text(" dBm connected RSSI", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = grey)
        Text(
            when { q == null -> ""; stale -> "last value"; else -> q.label }, Modifier.weight(1f).padding(bottom = 6.dp),
            style = MaterialTheme.typography.titleSmall, color = color, textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
    if (g.rssiHistory.isNotEmpty()) {
        RssiGraph(g.rssiHistory, nowNs, Modifier.fillMaxWidth().height(120.dp).padding(top = 6.dp))
        GraphKey()
    }
}

@Composable
private fun CharRow(c: GattCharReading, connected: Boolean, onRead: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(GattValues.name(c.uuid), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    BtLabels.charProperties(c.properties).joinToString(" · ").ifEmpty { "no properties" } +
                        "  (0x%02X)".format(c.properties),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                c.reading -> Text("reading…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                connected && c.properties and PROP_READ != 0 -> TextButton(onClick = onRead) { Text(if (c.value == null) "Read" else "Read again") }
            }
        }
        c.value?.let { v ->
            GattValues.decode(c.uuid, v)?.let { ValueRow("Value", it) }
            ValueRow("Hex", AdParser.hexSpaced(v).ifEmpty { "(empty)" })
        }
        c.readStatus?.takeIf { it != 0 }?.let { st ->
            ValueRow("Read", (if (BtLabels.needsPairing(st)) "needs pairing: " else "failed: ") + "${BtLabels.gattStatus(st)} ($st)")
        }
    }
}

// ---- Paired ----

@Composable
internal fun PairedPage(vm: BluetoothViewModel, onConnect: (String) -> Unit) {
    val p by vm.paired.collectAsStateWithLifecycle()
    val snap = p
    if (snap == null) { Hint("Reading paired devices…"); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ValueRow("A2DP codecs (this phone)", snap.a2dpCodecs?.joinToString(" · ")?.ifEmpty { MISSING } ?: MISSING)
        ValueRow("Headset noise reduction", snap.headsetNoiseReduction?.let { if (it) "yes" else "no" } ?: MISSING)
        ValueRow("Headset voice recognition", snap.headsetVoiceRecognition?.let { if (it) "yes" else "no" } ?: MISSING)
        if (snap.devices.isEmpty()) Hint("No paired devices. (Android also lists none while Bluetooth is off.)")
        for (d in snap.devices) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.alias ?: d.name ?: "<no name>", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (d.type == 2 || d.type == 3) TextButton(onClick = { onConnect(d.address) }) { Text("Connect") }
                    }
                    if (d.connectedProfiles.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                            d.connectedProfiles.sorted().forEach { BtTag(BtLabels.profileName(it), MaterialTheme.colorScheme.primary) }
                        }
                    }
                    BtExtrasRows.bondedRows(d).forEach { (k, v) -> ValueRow(k, v) }
                }
            }
        }
    }
}

// ---- Phone ----

@Composable
internal fun BtPhonePage(vm: BluetoothViewModel) {
    val info by vm.phone.collectAsStateWithLifecycle()
    val p = info
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("This phone's Bluetooth", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = vm::refreshPhone) { Text("Refresh") }
        }
        if (p == null) { Hint("Reading…"); return@Column }
        for ((group, rows) in BtExtrasRows.phoneGroups(p)) {
            BtSection(group)
            rows.forEach { (k, v) -> ValueRow(k, v) }
        }
    }
}
