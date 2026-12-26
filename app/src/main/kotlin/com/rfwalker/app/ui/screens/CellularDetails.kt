package com.rfwalker.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.SystemClock
import com.rfwalker.app.radio.cellular.AndroidMobileNetworkGateway
import com.rfwalker.app.ui.CellularInfoViewModel
import com.rfwalker.app.ui.MobileTraffic
import com.rfwalker.app.ui.TrafficPoint
import com.rfwalker.app.ui.shouldAskPhoneNumber
import com.rfwalker.core.cellular.CellularInfoRows
import com.rfwalker.core.cellular.CellularRows
import com.rfwalker.core.cellular.carrierAggregation
import com.rfwalker.core.cellular.headline
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.MobileNetwork
import com.rfwalker.core.model.PhoneNumberStatus
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.wifi.TrafficRate
import kotlinx.coroutines.delay

/** Rows with a value are shown; rows without one are behind "Show N empty fields" (same as Wi-Fi AP details). */
@Composable
internal fun RowsWithEmpty(rows: List<Pair<String, String?>>, key: String) {
    var showEmpty by rememberSaveable(key) { mutableStateOf(false) }
    val empty = rows.count { it.second == null }
    rows.forEach { (label, value) -> if (value != null || showEmpty) ValueRow(label, value ?: MISSING) }
    if (empty > 0) {
        TextButton(onClick = { showEmpty = !showEmpty }) {
            Text(if (showEmpty) "Hide empty fields" else "Show $empty empty fields", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SubTitle(text: String) {
    Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Details chip, below the identity rows: per-cell extras, the NR signal-strength leg in NSA, carrier aggregation. */
@Composable
internal fun CellExtrasSection(sim: SimCellReading, target: CellIdentity) {
    val rows = mutableListOf<Pair<String, String?>>()
    sim.cells.firstOrNull { it.identity == target }?.let { rows += CellularRows.cellExtras(it) }
    RowsWithEmpty(rows, "extras-${sim.subscriptionId}")
    val head = sim.headline()
    if (head?.fromSignalStrength == true) {
        SubTitle("NR leg (from signal strength)")
        RowsWithEmpty(CellularRows.signalLeg(head.signal, Rat.NR), "nrleg-${sim.subscriptionId}")
    }
    SubTitle("Carrier aggregation")
    RowsWithEmpty(CellularRows.carrierAggregation(sim.carrierAggregation()), "ca-${sim.subscriptionId}")
}

/**
 * SIM chip: registration (live), data and calls (live), SIM and carrier info and carrier config (read when the chip
 * opens and on change callbacks). The phone number permission is asked once, the first time the chip opens outside demo mode.
 */
@Composable
internal fun SimInfoSection(sim: SimCellReading) {
    val info: CellularInfoViewModel = hiltViewModel()
    val sims by info.sims.collectAsStateWithLifecycle()
    val configs by info.configs.collectAsStateWithLifecycle()
    val asked by info.phoneNumberAsked.collectAsStateWithLifecycle()
    val demo by info.demoMode.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val id = sim.subscriptionId
    val askNumber = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { info.loadSim(id) }
    LaunchedEffect(id) { info.loadSim(id) }
    LaunchedEffect(asked, demo) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_NUMBERS) == PackageManager.PERMISSION_GRANTED
        if (shouldAskPhoneNumber(demo, asked, granted)) {
            info.setPhoneNumberAsked()
            askNumber.launch(Manifest.permission.READ_PHONE_NUMBERS)
        }
    }

    SubTitle("Registration")
    if (sim.service == null) {
        Hint("Waiting for service state…")
    } else {
        RowsWithEmpty(CellularRows.registration(sim.service, sim.displayNetworkType), "reg-$id")
    }

    SubTitle("Data and calls")
    if (sim.data == null) Hint("Waiting for the data and call listeners…")
    else RowsWithEmpty(CellularInfoRows.data(sim.data, id), "data-$id")

    SubTitle("SIM and carrier")
    val details = sims[id]
    if (details == null) {
        Hint("Reading…")
    } else {
        RowsWithEmpty(CellularInfoRows.sim(details), "simdetails-$id")
        if (details.phoneNumberStatus == PhoneNumberStatus.NO_PERMISSION) {
            TextButton(onClick = { askNumber.launch(Manifest.permission.READ_PHONE_NUMBERS) }) {
                Text("Allow phone number", style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    SubTitle("Carrier config")
    when {
        id !in configs -> Hint("Reading…")
        configs[id] == null -> Hint("Not available: Android gave no carrier config for this SIM.")
        else -> {
            RowsWithEmpty(CellularInfoRows.carrierConfig(configs[id].orEmpty()), "config-$id")
            Hint("Raw values from the carrier's config on this phone. Bar thresholds decide the signal bars.")
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

private fun simTitle(subId: Int?, sims: List<SimCellReading>): String {
    val s = sims.firstOrNull { it.subscriptionId == subId } ?: return if (subId == null) "SIM not reported" else "subId $subId"
    return "SIM ${s.slotIndex + 1} · ${s.carrier ?: MISSING}"
}

@Composable
private fun TrafficRows(t: MobileTraffic?, iface: String?, nowNs: Long) {
    val down = MaterialTheme.colorScheme.primary
    val up = MaterialTheme.colorScheme.tertiary
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("↓ ${TrafficRate.format(t?.rate?.rxBytesPerSec)}", color = down, style = MaterialTheme.typography.titleLarge)
        Text("↑ ${TrafficRate.format(t?.rate?.txBytesPerSec)}", color = up, style = MaterialTheme.typography.titleLarge)
    }
    TrafficGraph(t?.history.orEmpty().map { TrafficPoint(it.elapsedNs, it.rxBytesPerSec, it.txBytesPerSec) }, nowNs, down, up)
    Hint(
        if (t == null) "Counters not available on this Android version."
        else "Measured on $iface by Android's traffic counters, all apps together. Not a speed test. 2 min.",
    )
}

/** Network sub-view: each mobile data network (IP layer, flags) with live traffic, plus all mobile traffic together. */
@Composable
internal fun MobileNetworkPage(sims: List<SimCellReading>) {
    val info: CellularInfoViewModel = hiltViewModel()
    val networks by info.networks.collectAsStateWithLifecycle()
    val traffic by info.traffic.collectAsStateWithLifecycle()
    val nowNs by produceState(SystemClock.elapsedRealtimeNanos()) {
        while (true) { value = SystemClock.elapsedRealtimeNanos(); delay(1_000) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (networks.isEmpty()) Text("No mobile data network right now.", style = MaterialTheme.typography.bodyLarge)
        networks.forEach { n -> MobileNetworkCard(n, sims, traffic[n.net.interfaceName], nowNs) }
        val total = traffic[AndroidMobileNetworkGateway.TOTAL_MOBILE]
        InfoCard("All mobile traffic") { TrafficRows(total, "all mobile interfaces", nowNs) }
        val withNet = networks.mapNotNull { it.subscriptionId }.toSet()
        sims.filter { it.subscriptionId !in withNet }.forEach {
            Hint("SIM ${it.slotIndex + 1} · ${it.carrier ?: MISSING}: no mobile data network on this SIM.")
        }
    }
}

@Composable
private fun MobileNetworkCard(n: MobileNetwork, sims: List<SimCellReading>, t: MobileTraffic?, nowNs: Long) {
    fun yn(v: Boolean?) = when (v) { true -> "yes"; false -> "no"; null -> MISSING }
    InfoCard("Mobile data · ${simTitle(n.subscriptionId, sims)}") {
        NetInfoRows(n.net, wifi = false)
        ValueRow("Roaming", when (n.notRoaming) { true -> "no"; false -> "yes"; null -> MISSING })
        ValueRow("Congested", when (n.notCongested) { true -> "no"; false -> "yes"; null -> MISSING })
        ValueRow("Suspended", when (n.notSuspended) { true -> "no"; false -> "yes"; null -> MISSING })
        ValueRow("Temporarily unmetered", yn(n.temporarilyNotMetered))
        SubTitle("Traffic")
        TrafficRows(t, n.net.interfaceName, nowNs)
    }
}

/** Phone sub-view: this phone's cellular capabilities and the emergency numbers per SIM. */
@Composable
internal fun CellularPhonePage(sims: List<SimCellReading>) {
    val info: CellularInfoViewModel = hiltViewModel()
    val caps by info.phone.collectAsStateWithLifecycle()
    val emergency by info.emergency.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { info.loadPhone() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        InfoCard("This phone's cellular") {
            val c = caps
            if (c == null) { Hint("Reading…"); return@InfoCard }
            RowsWithEmpty(CellularInfoRows.phone(c), "phonecaps")
            SubTitle("Telephony features")
            RowsWithEmpty(CellularInfoRows.features(c), "phonefeatures")
            Hint("IMEI, IMSI and ICCID need system permissions: not available to apps.")
        }
        InfoCard("Emergency numbers") {
            val e = emergency
            if (e == null) { Hint("Not available (refused or not read yet)."); return@InfoCard }
            if (e.isEmpty()) Hint("Android reported no emergency numbers.")
            e.toSortedMap().forEach { (subId, list) ->
                SubTitle(simTitle(subId, sims))
                CellularInfoRows.emergency(list).forEach { (num, text) -> ValueRow(num, text) }
            }
            Hint("Numbers this phone treats as emergency calls, with where Android learned them.")
        }
    }
}
