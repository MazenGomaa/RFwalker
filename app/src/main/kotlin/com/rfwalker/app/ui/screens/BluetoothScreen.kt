package com.rfwalker.app.ui.screens

import com.rfwalker.core.format.Plural
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.app.settings.LocalThresholds
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.permissions.Feature
import com.rfwalker.app.ui.capability.LocalFeatureGate
import com.rfwalker.app.ui.capability.NotSupported
import com.rfwalker.core.capability.Feature as Cap
import com.rfwalker.app.radio.ble.ClassicScanController
import com.rfwalker.app.ui.LandOnEdge
import com.rfwalker.app.ui.ListTouch
import com.rfwalker.app.ui.tabEdgeSwipe
import com.rfwalker.app.ui.trackTouch
import com.rfwalker.app.ui.BluetoothViewModel
import com.rfwalker.app.ui.BtUi
import com.rfwalker.app.ui.isChangingConfigurations
import com.rfwalker.core.ble.AdParser
import com.rfwalker.core.ble.BeaconDecoder
import com.rfwalker.core.ble.BeepRate
import com.rfwalker.core.ble.BleAddressKind
import com.rfwalker.core.ble.BleDevice
import com.rfwalker.core.ble.BleFreshness
import com.rfwalker.core.ble.BleIdentify
import com.rfwalker.core.ble.BleListOrder
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.rfwalker.core.ble.BleQuality
import com.rfwalker.core.ble.BleRows
import com.rfwalker.core.ble.CompanyIds
import com.rfwalker.core.ble.RssiSample
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.track.TrackTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val BT_TABS = listOf("Devices", "Connect", "Paired", "Phone")
private const val PAGE_CONNECT = 1
private const val PAGE_PAIRED = 2
private const val PAGE_PHONE = 3
internal const val NS = 1_000_000_000L

internal fun bleQualityColor(q: BleQuality): Color = when (q) {
    BleQuality.EXCELLENT -> Color(0xFF43A047)
    BleQuality.GOOD -> Color(0xFF9CCC65)
    BleQuality.FAIR -> Color(0xFFFFB300)
    BleQuality.POOR -> Color(0xFFEF5350)
}

internal fun f1(v: Double) = String.format(Locale.ROOT, "%.1f", v)
internal fun secondsAgo(nowNs: Long, ns: Long) = "${((nowNs - ns) / NS).coerceAtLeast(0)} s ago"

@Composable
fun BluetoothScreen(vm: BluetoothViewModel = hiltViewModel()) {
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    Gate(demo, Feature.BLUETOOTH) { BluetoothContent(vm, demo) }
}

@Composable
private fun BluetoothContent(vm: BluetoothViewModel, demo: Boolean) {
    val onTrack = LocalOpenTrack.current
    val gate = LocalFeatureGate.current
    val bleOn = gate.isOn(Cap.BLE_SCAN)
    val classicOn = gate.isOn(Cap.BT_CLASSIC)
    // Held while this screen is visible; the source keeps scanning 15 s after it leaves (tab switches never restart it).
    // Never held when the capability check cut the LE scan.
    if (bleOn) HoldSource(vm.source, "ui.ble")
    val status by vm.source.status.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val starred by vm.starred.collectAsStateWithLifecycle()
    val classic by vm.classicState.collectAsStateWithLifecycle()
    val pager = rememberPagerState { BT_TABS.size }
    LandOnEdge(pager, "bluetooth")
    val scope = rememberCoroutineScope()
    // Classic inquiry disturbs Wi-Fi/BLE: it never outlives the screen.
    // A GATT connection and the profile proxies never outlive the screen either. Rotation is not leaving.
    val context = LocalContext.current
    DisposableEffect(Unit) {
        onDispose { if (!context.isChangingConfigurations()) { vm.stopClassic(); vm.setConnectPageActive(false); vm.stopPaired() } }
    }
    LaunchedEffect(pager.settledPage) {
        vm.setConnectPageActive(pager.settledPage == PAGE_CONNECT)
        if (pager.settledPage == PAGE_PAIRED && classicOn) vm.startPaired() else vm.stopPaired()
        if (pager.settledPage == PAGE_PHONE) vm.refreshPhone()
    }
    val goConnect: (String) -> Unit = { address ->
        vm.selectConnect(address)
        scope.launch { pager.animateScrollToPage(PAGE_CONNECT) }
    }

    Column(Modifier.padding(horizontal = 16.dp)) {
        StatusBanner(status, "Bluetooth")
        HeaderRow(ui, classic, status == SourceStatus.Running || demo, vm::scanClassic, classicOn)
        ScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 0.dp) {
            BT_TABS.forEachIndexed { i, title ->
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }) {
                    Text(
                        title, Modifier.padding(vertical = 12.dp, horizontal = 4.dp), maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (pager.currentPage == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize().tabEdgeSwipe(), beyondViewportPageCount = 1, verticalAlignment = Alignment.Top) { page ->
            when (page) {
                0 -> if (bleOn) DevicesPage(ui, starred.keys, onStar = vm::setStarred, onTrack = { address -> onTrack(TrackTarget.Ble(address)) }, onConnect = goConnect)
                else NotSupported(Cap.BLE_SCAN, gate)
                PAGE_CONNECT -> ConnectPage(vm, ui)
                PAGE_PAIRED -> if (classicOn) PairedPage(vm, goConnect) else NotSupported(Cap.BT_CLASSIC, gate)
                else -> BtPhonePage(vm)
            }
        }
    }
}

@Composable
private fun HeaderRow(ui: BtUi, classic: ClassicScanController.Ui, canScan: Boolean, onClassic: () -> Unit, classicOn: Boolean) {
    val live = ui.devices.count { !it.grey }
    val rate = ui.devices.sumOf { if (it.grey) 0.0 else it.advertsPerSecond }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(Plural.of(live, "device"), style = MaterialTheme.typography.titleMedium)
            Text(
                "${f1(rate)} adverts/s" + (ui.scan?.let { s ->
                    " · scan " + (if (s.scanning) (if (s.extendedScan == true) "extended" else "legacy") else "stopped") +
                        // While recording with the screen off or in low power the scan sees only starred devices.
                        (s.filteredTo?.let { " · filtered to $it starred" } ?: "")
                } ?: ""),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            classic.message?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error) }
            if (!classicOn) {
                // Capability check cut classic Bluetooth: no Scan classic button.
                Text(
                    "Scan classic: off (Settings > Phone capabilities)",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (classicOn) {
            OutlinedButton(onClick = onClassic, enabled = canScan && !classic.running) {
                Text(if (classic.running) "Classic… ${classic.found}" else "Scan classic")
            }
        }
    }
}

// ---- Devices ----

@Composable
private fun DevicesPage(
    ui: BtUi, starred: Set<String>, onStar: (String, String?, BleAddressKind?, Boolean) -> Unit, onTrack: (String) -> Unit, onConnect: (String) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // An expanded card holds the row order, so it must not stay "open" after its device is gone.
    LaunchedEffect(ui.devices) { if (ui.devices.none { it.address == open }) open = null }
    if (ui.devices.isEmpty()) {
        Text(
            "No devices yet. BLE adverts usually arrive within a few seconds.",
            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    // Values change every second, the order every 5 s; rows stay put while a card is open or the list is in use.
    val listState = rememberLazyListState()
    val order = remember { BleListOrder() }
    val touch = remember { ListTouch() }
    val frozen = open != null || listState.isScrollInProgress || touch.holdsOrder(SystemClock.uptimeMillis())
    val devices = order.apply(ui.devices, starred, ui.nowNs, frozen)
    LazyColumn(
        Modifier.trackTouch(touch),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp),
    ) {
        items(devices, key = { it.address }) { d ->
            val on = d.address.uppercase() in starred
            DeviceCard(d, ui.nowNs, open == d.address, on, { onStar(d.address, d.name, d.kind, !on) }, { open = if (open == d.address) null else d.address }, onTrack, onConnect)
        }
    }
}

@Composable
private fun DeviceCard(d: BleDevice, nowNs: Long, expanded: Boolean, starred: Boolean, onStar: () -> Unit, onToggle: () -> Unit, onTrack: (String) -> Unit, onConnect: (String) -> Unit) {
    val rssiKnown = d.smoothedRssiDbm.isFinite()
    val q = if (rssiKnown) BleQuality.of(d.smoothedRssiDbm, LocalThresholds.current[ThresholdKey.BLE_RSSI]) else null
    Card(Modifier.fillMaxWidth().alpha(if (d.grey) 0.45f else 1f).clickable(onClick = onToggle)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DeviceTitle(d, MaterialTheme.typography.titleMedium, Modifier.weight(1f))
                // Starred = a survey target; with the screen off or in low power the scan looks only for starred devices.
                IconButton(onClick = onStar, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (starred) "Unstar ${d.address}" else "Star ${d.address}",
                        tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (rssiKnown) "${f1(d.smoothedRssiDbm)} dBm" else MISSING,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = q?.let { bleQualityColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                d.companyIds.firstOrNull()?.let { BtTag(CompanyIds.name(it) ?: CompanyIds.hex(it)) }
                d.latest?.let { a -> BeaconDecoder.decode(a.manufacturerData, a.serviceData).forEach { BtTag(it.format) } }
                if (d.kind.rotates) BtTag("rotating")
                if (d.isClassic) BtTag("Classic")
                if (d.latest?.legacy == false) BtTag("extended")
            }
            Text(
                "${d.address} · raw ${d.rawRssiDbm ?: MISSING} dBm · " +
                    "${f1(d.advertsPerSecond)}/s" + if (d.grey) " · ${secondsAgo(nowNs, d.lastSeenNs)}" else "",
                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (starred && d.kind.rotates) {
                // A private address changes (about every 15 min or more often); the star stays on this address.
                Text(
                    "This address changes over time, so the star may lose the device. Star a device with a public or random static address to record it.",
                    Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
                )
            }
            if (expanded) DeviceDetails(d, nowNs, onTrack, onConnect)
        }
    }
}

/**
 * The device's name, or for a nameless device what its advert says about it ([BleIdentify]) in italics and the
 * secondary colour, so a derived label never looks like a name. "<no name>" when the advert says nothing useful.
 */
@Composable
internal fun DeviceTitle(d: BleDevice, style: TextStyle, modifier: Modifier = Modifier) {
    val name = d.name
    val id = if (name == null) BleIdentify.of(d) else null
    Text(
        name ?: id?.label ?: "<no name>", modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style,
        fontStyle = if (id != null) FontStyle.Italic else FontStyle.Normal,
        color = if (name == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
internal fun BtTag(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(text, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
internal fun BtSection(text: String) =
    Text(text, Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall)

@Composable
private fun DeviceDetails(d: BleDevice, nowNs: Long, onTrack: (String) -> Unit, onConnect: (String) -> Unit) {
    Column(Modifier.padding(top = 6.dp)) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            // GATT needs an LE device that accepts connections (non-connectable adverts say so).
            if (d.isBle && d.latest?.connectable != false) {
                TextButton(onClick = { onConnect(d.address) }) { Text("Connect") }
            }
            TextButton(onClick = { onTrack(d.address) }) { Text("Track") }
        }
        if (d.name == null) {
            val blankSent = d.latest?.let { a -> a.name != null || a.cachedName != null } == true || d.classic?.name != null
            ValueRow("Name", if (blankSent) "blank (only spaces sent)" else "none advertised or cached")
            BleIdentify.of(d)?.let { ValueRow("Identified as", "${it.label} (from ${it.basis}; derived, not a name)") }
        }
        ValueRow("Address kind", d.kind.label)
        ValueRow("First seen", secondsAgo(nowNs, d.firstSeenNs))
        ValueRow("Last seen", secondsAgo(nowNs, d.lastSeenNs))
        ValueRow("Adverts received", d.adverts.toString())
        ValueRow("Companies seen", d.companyIds.joinToString(" · ") { CompanyIds.label(it) }.ifEmpty { MISSING })
        d.latest?.let { a ->
            BtSection("Last advert")
            BleRows.advertRows(a).forEach { (k, v) -> ValueRow(k, v) }
            BeaconDecoder.decode(a.manufacturerData, a.serviceData).forEach { dec ->
                BtSection(dec.format)
                dec.rows.forEach { (k, v) -> ValueRow(k, v) }
            }
            BtSection("AD structures (raw)")
            val rows = BleRows.structureRows(a)
            if (rows.isEmpty()) ValueRow("Raw bytes", MISSING) else rows.forEach { (k, v) -> ValueRow(k, v) }
        }
        d.classic?.let { c ->
            BtSection("Classic discovery")
            ValueRow("Name", BleRows.quoted(c.name))
            ValueRow("RSSI", c.rssiDbm?.let { "${it.value} dBm" } ?: MISSING)
            ValueRow("Major class", c.majorClass?.let { "0x%04X".format(it) } ?: MISSING)
            ValueRow("Device class", c.deviceClass?.let { "0x%04X".format(it) } ?: MISSING)
            ValueRow("Device type", AdParser.deviceTypeLabel(c.deviceType) ?: MISSING)
        }
    }
}
