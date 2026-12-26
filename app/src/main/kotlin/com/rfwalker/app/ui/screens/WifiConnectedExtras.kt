package com.rfwalker.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.rfwalker.app.ui.TrafficPoint
import com.rfwalker.app.ui.WifiUiState
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiNetInfo
import com.rfwalker.core.model.WifiPhoneCaps
import com.rfwalker.core.wifi.TrafficRate
import com.rfwalker.core.wifi.securityTypeLabel
import kotlin.math.max

private fun yn(v: Boolean?) = when (v) { true -> "yes"; false -> "no"; null -> MISSING }

/** Extra WifiInfo rows for the main link card (security, hidden, Passpoint, Wi-Fi 7 multi-link). */
@Composable
internal fun LinkInfoRows(link: WifiLinkReading) {
    ValueRow("Security (link)", link.currentSecurityType?.let { securityTypeLabel(it) } ?: MISSING)
    if (link.hiddenSsid) ValueRow("Hidden network", "yes")
    if (link.passpointFqdn != null || link.passpointProvider != null) {
        ValueRow("Passpoint", listOfNotNull(link.passpointProvider, link.passpointFqdn).joinToString(" · "))
    }
    link.apMldMac?.let { ValueRow("Multi-link (MLO)", "MLD $it" + (link.apMloLinkId?.let { id -> " · link $id" } ?: "") + (link.associatedMloLinks?.let { n -> " · $n links" } ?: "")) }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** IP layer of the connected network: addresses, gateway, DNS, DHCP, MTU, and Android's status flags. */
@Composable
internal fun NetworkCard(link: WifiLinkReading) {
    val n = link.net
    Section("Network (IP)") {
        if (n == null) { Text("Not reported by Android yet.", style = MaterialTheme.typography.bodyMedium); return@Section }
        NetInfoRows(n)
    }
}

/** IP-layer rows shared by the Wi-Fi link card and the cellular Network sub-view. Wi-Fi-only rows hide when empty. */
@Composable
internal fun NetInfoRows(n: WifiNetInfo, wifi: Boolean = true) {
    ValueRow("Interface", n.interfaceName ?: MISSING)
    ValueRow("IPv4", n.ipv4.joinToString("\n").ifEmpty { MISSING })
    ValueRow("IPv6", n.ipv6.joinToString("\n").ifEmpty { MISSING })
    ValueRow("Gateway", n.gateways.joinToString("\n").ifEmpty { MISSING })
    ValueRow("DNS", n.dnsServers.joinToString("\n").ifEmpty { MISSING })
    ValueRow("Private DNS", when (n.privateDnsActive) { true -> n.privateDnsServer ?: "on (automatic)"; false -> "off"; null -> MISSING })
    n.domains?.let { ValueRow("Search domains", it) }
    if (wifi || n.dhcpServer != null) ValueRow("DHCP server", n.dhcpServer ?: MISSING)
    ValueRow("MTU", n.mtu?.toString() ?: MISSING)
    n.nat64Prefix?.let { ValueRow("NAT64 prefix", it) }
    ValueRow("Internet validated", yn(n.validated))
    if (wifi) ValueRow("Captive portal", yn(n.captivePortal))
    ValueRow("Unmetered", yn(n.notMetered))
    ValueRow("Bandwidth ↓/↑", if (n.estDownKbps == null && n.estUpKbps == null) MISSING else "${kbps(n.estDownKbps)} / ${kbps(n.estUpKbps)}")
    Note("Bandwidth is Android's own estimate, not a measurement.")
    n.signalStrength?.let { ValueRow("Signal (Android)", "$it dBm") }
}

private fun kbps(v: Int?) = when {
    v == null -> MISSING
    v >= 1000 -> "${v / 1000} Mbps"
    else -> "$v kbps"
}

/** Measured bytes per second on the Wi-Fi interface (TrafficStats counters), with a 2-minute graph. */
@Composable
internal fun TrafficCard(state: WifiUiState, nowNs: Long) {
    val iface = state.link?.counters?.interfaceName
    Section("Traffic") {
        val t = state.traffic
        val down = MaterialTheme.colorScheme.primary
        val up = MaterialTheme.colorScheme.tertiary
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("↓ ${TrafficRate.format(t?.rxBytesPerSec)}", color = down, style = MaterialTheme.typography.titleLarge)
            Text("↑ ${TrafficRate.format(t?.txBytesPerSec)}", color = up, style = MaterialTheme.typography.titleLarge)
        }
        TrafficGraph(state.trafficHistory, nowNs, down, up)
        Note(
            if (iface == null) "Counters not available on this Android version."
            else "Measured on $iface by Android's traffic counters, all apps together. Not a speed test. 2 min.",
        )
    }
}

@Composable
internal fun TrafficGraph(points: List<TrafficPoint>, nowNs: Long, down: Color, up: Color) {
    val axis = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(48.dp).padding(top = 4.dp)) {
        drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        if (points.size < 2) return@Canvas
        val top = max(1.0, points.maxOf { max(it.rxBytesPerSec ?: 0.0, it.txBytesPerSec ?: 0.0) })
        fun line(sel: (TrafficPoint) -> Double?, color: Color) {
            val path = Path()
            var started = false
            points.forEach { p ->
                val v = sel(p) ?: run { started = false; return@forEach }
                val x = (size.width * (1.0 - (nowNs - p.elapsedNs).toDouble() / 120_000_000_000L)).toFloat().coerceIn(0f, size.width)
                val y = (size.height * (1.0 - v / top)).toFloat()
                if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 3f))
        }
        line({ it.rxBytesPerSec }, down)
        line({ it.txBytesPerSec }, up)
    }
}

/** What this phone's Wi-Fi hardware and Android version support. */
@Composable
internal fun PhoneCapsCard(caps: WifiPhoneCaps?) {
    Section("This phone's Wi-Fi") {
        if (caps == null) { Text("Could not be read.", style = MaterialTheme.typography.bodyMedium); return@Section }
        CapsGroup("Bands", caps.bands)
        CapsGroup("Standards", caps.standards)
        CapsGroup("Security", caps.security)
        CapsGroup("Features", caps.features)
        ValueRow("Scan throttling (Android)", when (caps.scanThrottleEnabled) { true -> "on (4 scans / 2 min)"; false -> "off"; null -> MISSING })
        ValueRow("Signal levels (bars)", caps.maxSignalLevel?.let { "0–$it" } ?: MISSING)
        Note("Channels allowed in this country: not available, the API needs system-only constants.")
    }
}

@Composable
private fun CapsGroup(name: String, m: Map<String, Boolean?>) {
    if (m.isEmpty()) return
    Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    m.forEach { (k, v) -> ValueRow(k, yn(v)) }
}
