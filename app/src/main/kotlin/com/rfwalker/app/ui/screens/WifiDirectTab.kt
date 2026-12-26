package com.rfwalker.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.rfwalker.app.radio.wifi.P2pUiState
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.format.Plural
import com.rfwalker.core.model.P2pPeer
import com.rfwalker.core.wifi.P2pLabels
import com.rfwalker.core.wifi.P2pSeen

private fun statusText(p: P2pPeer, gone: Boolean) = if (gone) "gone" else P2pLabels.status(p.status)

/** Rows for one Wi-Fi Direct peer. A null value means the peer or the platform did not give it. */
internal fun peerDetailRows(p: P2pPeer, gone: Boolean): List<Pair<String, String?>> {
    val w = p.wfd
    val vendorOuis = p.vendorIes.filter { it.id == 221 && it.bytes.size >= 3 }
        .map { ie -> (0..2).joinToString(":") { "%02X".format(ie.bytes[it].toInt() and 0xFF) } }.distinct()
    return listOf(
        "Device type" to (P2pLabels.deviceType(p.primaryType)?.let { "$it · ${p.primaryType}" }),
        "Secondary type" to (P2pLabels.deviceType(p.secondaryType)?.let { "$it · ${p.secondaryType}" }),
        "Status" to statusText(p, gone),
        "Group owner" to if (p.isGroupOwner) "yes" else "no",
        "WPS methods" to P2pLabels.wpsMethods(p.wpsPbc, p.wpsKeypad, p.wpsDisplay),
        "Service discovery" to if (p.serviceDiscovery) "yes" else "no",
        "Wi-Fi Display (Miracast)" to w?.let { if (it.enabled) P2pLabels.wfdDeviceType(it.deviceType) else "off" },
        "Display session" to w?.takeIf { it.enabled }?.let { if (it.sessionAvailable) "available" else "busy" },
        "Display max rate" to w?.takeIf { it.enabled && it.maxThroughputMbps > 0 }?.let { "${it.maxThroughputMbps} Mbps (as the peer reports it)" },
        "Display control port" to w?.takeIf { it.enabled && it.controlPort > 0 }?.let { "${it.controlPort}" },
        "Content protection" to w?.takeIf { it.enabled }?.let { if (it.contentProtection) "HDCP yes" else "no" },
        "Wi-Fi Display R2" to w?.r2Supported?.let { if (it) "yes" else "no" },
        "Display device info" to w?.deviceInfoRaw?.let { "0x%04X".format(it) },
        "Vendor elements" to vendorOuis.ifEmpty { null }?.joinToString(", "),
        "IP address" to p.ipAddress,
    )
}

@Composable
internal fun DirectTab(state: P2pUiState, nowNs: Long, onScan: () -> Unit, onStop: () -> Unit) {
    LazyColumn(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "head") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.scanning) OutlinedButton(onClick = onStop) { Text("Stop") }
                    else Button(onClick = onScan, enabled = state.supported != false) { Text("Scan") }
                    val left = state.scanEndsAtNs?.let { ((it - nowNs) / 1_000_000_000L).coerceAtLeast(0) }
                    Text(
                        if (state.scanning) "  Looking for Wi-Fi Direct devices · ${left ?: MISSING} s left"
                        else "  ${Plural.of(state.peers.size, "device")} seen",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                state.message?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                }
                Text(
                    "Wi-Fi Direct devices nearby: TVs, printers, phones. Only devices that are discoverable right now " +
                        "answer (for example a phone with its Wi-Fi Direct screen open). Nothing is connected.",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.peers.isEmpty() && !state.scanning && state.supported == true && state.message == null) {
            item(key = "none") { Text("No Wi-Fi Direct devices answered.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(state.peers, key = { it.peer.mac }) { seen -> PeerCard(seen, nowNs) }
    }
}

@Composable
private fun PeerCard(seen: P2pSeen, nowNs: Long) {
    val p = seen.peer
    val ageS = ((nowNs - seen.lastSeenNs) / 1_000_000_000L).coerceAtLeast(0)
    Card(
        Modifier.fillMaxWidth().alpha(if (seen.gone) 0.45f else 1f),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(p.name ?: MISSING, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Text(statusText(p, seen.gone), style = MaterialTheme.typography.labelLarge)
            }
            Text(
                p.mac + "  ·  seen ${ageS} s ago",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            peerDetailRows(p, seen.gone).forEach { (label, value) -> if (value != null) ValueRow(label, value) }
        }
    }
}
