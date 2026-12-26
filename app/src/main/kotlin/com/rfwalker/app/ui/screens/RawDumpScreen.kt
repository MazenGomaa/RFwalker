package com.rfwalker.app.ui.screens

import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.app.settings.LocalThresholds
import com.rfwalker.app.ui.capability.LocalFeatureGate
import com.rfwalker.app.ui.capability.cutHeadline
import com.rfwalker.core.capability.Feature as Cap
import com.rfwalker.core.capability.sourceFeature
import com.rfwalker.core.source.SourceId
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfwalker.app.debug.DebugLogExporter
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.core.cellular.RawDump
import com.rfwalker.app.demo.DemoCellularInfoGateway
import com.rfwalker.app.radio.cellular.AndroidCellularInfoGateway
import com.rfwalker.app.radio.cellular.CellularInfoGateway
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.rfwalker.core.format.AppTime
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.wifi.WifiRawDump
import com.rfwalker.core.gnss.GnssRawDump
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

@HiltViewModel
class RawDumpViewModel @Inject constructor(
    private val registry: SourceRegistry,
    val exporter: DebugLogExporter,
    private val realInfo: AndroidCellularInfoGateway,
    private val demoInfo: DemoCellularInfoGateway,
    private val realBt: com.rfwalker.app.radio.ble.AndroidBtExtrasGateway,
    private val demoBt: com.rfwalker.app.demo.DemoBtInfoGateway,
    private val gattHolder: com.rfwalker.app.radio.ble.GattSnapshotHolder,
) : ViewModel() {
    /**
     * This phone's Bluetooth, paired devices (profile proxies get 1.5 s to connect, then are released) and the
     * Bluetooth screen's last GATT snapshot, for the Bluetooth chip.
     */
    suspend fun btExtras(): String = withContext(Dispatchers.IO) {
        val g: com.rfwalker.app.radio.ble.BtInfoGateway = if (registry.demoMode.value) demoBt else realBt
        runCatching {
            val paired = AtomicReference<com.rfwalker.core.model.PairedSnapshot?>() // set from another thread
            val h = g.paired { paired.set(it) }
            try { kotlinx.coroutines.delay(1_500) } finally { runCatching { h.close() } }
            com.rfwalker.core.ble.BtExtrasRows.dump(g.phoneInfo(), paired.get(), gattHolder.last.value)
        }.getOrElse { "\nBluetooth extras failed: $it\n" }
    }

    val cellular = registry.cellular
    val wifi = registry.wifi
    val gnss = registry.gnss
    val ble = registry.ble
    val demoMode = registry.demoMode

    /** On-demand values (SIM info, carrier config, phone, emergency numbers), read once per SIM list. */
    suspend fun info(subIds: List<Int>): String = withContext(Dispatchers.IO) {
        val g: CellularInfoGateway = if (registry.demoMode.value) demoInfo else realInfo
        runCatching {
            RawDump.formatInfo(
                sims = subIds.mapNotNull { g.simDetails(it) },
                configs = subIds.associateWith { g.carrierConfig(it) },
                phone = g.phoneCaps(),
                emergency = g.emergencyNumbers(),
            )
        }.getOrElse { "\nOn-demand cellular info failed: $it\n" }
    }
}

/** Android's clipboard fails above roughly 1 MB; one dump is far smaller, but stay safe. */
private const val MAX_COPY_CHARS = 400_000

/** Shown in the Bluetooth dump until phone info, paired devices and the GATT snapshot are read. */
private const val BT_EXTRAS_READING =
    "\n== This phone, paired devices, last GATT connection ==\nreading… (about 2 s; save after this line is replaced)\n"

/** Live raw dump of the cellular source: the platform's own text for every cell. Pause to freeze it for copying. */
@Composable
fun RawDumpScreen(
    vm: RawDumpViewModel = hiltViewModel(),
    gnssExtras: com.rfwalker.app.ui.GnssViewModel = hiltViewModel(),
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableIntStateOf(0) } // 0 = cellular, 1 = Wi-Fi, 2 = GNSS, 3 = Bluetooth
    // A source the capability check cut is never held here; its chip says so instead.
    val gate = LocalFeatureGate.current
    val kindFeature = sourceFeature(
        when (kind) { 0 -> SourceId.CELLULAR; 1 -> SourceId.WIFI; 2 -> SourceId.GNSS; else -> SourceId.BLE },
    )
    val kindCut = kindFeature != null && !gate.isOn(kindFeature)
    if (!kindCut) when (kind) {
        0 -> HoldSource(vm.cellular, "ui.rawdump")
        1 -> HoldSource(vm.wifi, "ui.rawdump.wifi")
        2 -> HoldSource(vm.gnss, "ui.rawdump.gnss")
        else -> HoldSource(vm.ble, "ui.rawdump.ble")
    }
    val bleBatch by latestBatch(vm.ble)
    // The GNSS dump also carries raw measurements and phone GNSS info, registered only while it is shown.
    val demoNow by vm.demoMode.collectAsStateWithLifecycle()
    // Same rule as the GNSS screen: measurements only once the GNSS source runs (engine requested).
    val gnssStatus by vm.gnss.status.collectAsStateWithLifecycle()
    val gnssRunning = gnssStatus == com.rfwalker.core.source.SourceStatus.Running
    // Lifecycle effect: Save / share opens a share sheet (activity stop/start); ON_STOP must always unregister.
    androidx.lifecycle.compose.LifecycleStartEffect(kind == 2 && gnssRunning, kind == 2, demoNow) {
        gnssExtras.showMeasurements(kind == 2 && gnssRunning && gate.isOn(Cap.GNSS_MEASUREMENTS))
        gnssExtras.showNmea(kind == 2 && gnssRunning)
        gnssExtras.showNav(kind == 2 && gnssRunning && gate.isOn(Cap.GNSS_NAV_MESSAGES))
        gnssExtras.showPhone(kind == 2)
        onStopOrDispose {
            gnssExtras.showMeasurements(false); gnssExtras.showNmea(false); gnssExtras.showNav(false)
            gnssExtras.showPhone(false)
        }
    }
    val gnssNmea by gnssExtras.nmeaState.collectAsStateWithLifecycle()
    val gnssNav by gnssExtras.navState.collectAsStateWithLifecycle()
    val gnssRaw by gnssExtras.measurementState.collectAsStateWithLifecycle()
    val gnssPhone by gnssExtras.phoneInfo.collectAsStateWithLifecycle()
    val batch by latestBatch(vm.cellular)
    val wifiBatch by latestBatch(vm.wifi)
    val gnssBatch by latestBatch(vm.gnss)
    var lastScan by remember { mutableStateOf<ReadingBatch<WifiReading>?>(null) }
    LaunchedEffect(wifiBatch) {
        wifiBatch?.let { b -> if (b.items.any { it is WifiApReading } || b.items.isEmpty()) lastScan = b }
    }
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    val gnssThresholds = LocalThresholds.current[ThresholdKey.GNSS_CN0]
    val subIds = batch?.items?.map { it.subscriptionId }.orEmpty()
    val infoText by produceState("", demo, subIds) { value = if (subIds.isEmpty()) "" else vm.info(subIds) }
    // Placeholder while the extras load (profile proxies take 1.5 s), so a dump saved too early says so.
    val btText by produceState("", kind == 3, demo) {
        if (kind == 3) { value = BT_EXTRAS_READING; value = vm.btExtras() } else value = ""
    }
    var frozen by remember { mutableStateOf<String?>(null) }
    val label = when (kind) { 0 -> "cellular"; 1 -> "Wi-Fi"; 2 -> "GNSS"; else -> "Bluetooth" }

    val live = if (kindCut && kindFeature != null) {
        listOf(
            "${cutHeadline(kindFeature, gate)}.",
            gate.why(kindFeature),
            "Change it in Settings > Phone capabilities.",
        ).joinToString("\n")
    } else if (kind == 0) {
        batch?.let { tPlusLine(it.elapsedNs) + RawDump.format(it.wallMs, it.elapsedNs, it.items, demo) + infoText }
            ?: "No cellular data yet. Open the Cellular tab, grant the permissions, and wait a few seconds."
    } else if (kind == 2) {
        gnssBatch?.let {
            tPlusLine(it.elapsedNs) + GnssRawDump.format(it.wallMs, it.elapsedNs, it.items, demo, gnssThresholds) +
                com.rfwalker.core.gnss.GnssRawRows.dump(
                    gnssRaw.latest, gnssPhone,
                    "running=${gnssRaw.running} events=${gnssRaw.events} supported=${gnssRaw.supported ?: "-"} message=${gnssRaw.message ?: "-"}",
                ) + com.rfwalker.core.gnss.GnssRawRows.messagesDump(
                    gnssNmea.data.recent, gnssNmea.data.counts, gnssNmea.data.total, gnssNmea.data.fix,
                    android.os.SystemClock.elapsedRealtimeNanos(),
                    gnssNav.data.recent, gnssNav.data.counts, gnssNav.data.total,
                    "running=${gnssNav.running} supported=${gnssNav.supported ?: "-"} message=${gnssNav.message ?: "-"}",
                )
        }
            ?: "No GNSS data yet. The GNSS engine runs while this dump is open; satellites can take a few seconds (try near a window)."
    } else if (kind == 3) {
        bleBatch?.let { b ->
            tPlusLine(b.elapsedNs) + "Bluetooth raw dump (${if (demo) "DEMO data" else "real"}), batch received at elapsedNs=${b.elapsedNs}" +
                com.rfwalker.core.ble.BleRows.dump(
                    b.items.filterIsInstance<com.rfwalker.core.model.BleAdvReading>(),
                    b.items.filterIsInstance<com.rfwalker.core.model.BleScanInfo>().lastOrNull(),
                ) + btText
        } ?: "No Bluetooth data yet. The BLE scan runs while this dump is open; adverts arrive within a few seconds."
    } else {
        lastScan?.let { tPlusLine(it.elapsedNs) + WifiRawDump.format(it.wallMs, it.elapsedNs, it.measuredElapsedNs, it.items.filterIsInstance<WifiApReading>(), demo) }
            ?: "No Wi-Fi scan yet. Open the Wi-Fi tab, grant the permissions, and wait a few seconds."
    }
    val text = frozen ?: live

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = kind == 0, onClick = { kind = 0; frozen = null }, label = { Text("Cellular") })
            FilterChip(selected = kind == 1, onClick = { kind = 1; frozen = null }, label = { Text("Wi-Fi") })
            FilterChip(selected = kind == 2, onClick = { kind = 2; frozen = null }, label = { Text("GNSS") })
            FilterChip(selected = kind == 3, onClick = { kind = 3; frozen = null }, label = { Text("BT") })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { frozen = if (frozen == null) live else null }) {
                Text(if (frozen == null) "Pause" else "Resume")
            }
            Button(onClick = {
                val clip = if (text.length > MAX_COPY_CHARS) text.takeLast(MAX_COPY_CHARS) else text
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("RF Walker $label dump", clip))
                onMessage("Dump copied.")
            }) { Text("Copy") }
            Button(onClick = {
                scope.launch {
                    val file = vm.exporter.writeNamed(when (kind) { 0 -> "rfwalker-cell-dump"; 1 -> "rfwalker-wifi-dump"; 2 -> "rfwalker-gnss-dump"; else -> "rfwalker-ble-dump" }, text)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.logs", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "RF Walker $label raw dump")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, "Share $label dump").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text("Save / share") }
        }
        Text(
            text,
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
        )
    }
}

/** First line of a dump: when the reading was taken, in T+ seconds since the app started. */
private fun tPlusLine(elapsedNs: Long): String =
    "Reading taken at ${AppTime.label(elapsedNs / 1_000_000 - android.os.Process.getStartElapsedRealtime())} (since the app started)\n"
