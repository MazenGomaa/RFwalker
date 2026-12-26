package com.rfwalker.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rfwalker.app.radio.gnss.GnssMeasurementUiState
import com.rfwalker.app.radio.gnss.GnssStreamController
import com.rfwalker.app.ui.NavView
import com.rfwalker.app.ui.NmeaView
import com.rfwalker.core.gnss.GpsLnav
import com.rfwalker.core.gnss.NavMessageLabels
import com.rfwalker.core.gnss.Nmea
import com.rfwalker.core.gnss.NmeaFixInfo
import androidx.compose.material3.FilterChip
import androidx.compose.ui.text.font.FontFamily
import com.rfwalker.core.format.MISSING
import com.rfwalker.core.gnss.GnssRawLabels
import com.rfwalker.core.gnss.GnssRawMath
import com.rfwalker.core.gnss.GnssRawRows
import com.rfwalker.core.gnss.MapsLink
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssAntenna
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssMeasurementReading
import com.rfwalker.core.model.GnssPhoneInfo
import java.util.Locale

private fun fmt(v: Double?, digits: Int) = v?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, "%.${digits}f", it) } ?: MISSING

@Composable
private fun SectionTitle(text: String, top: Dp = 12.dp) =
    Text(text, Modifier.padding(top = top, bottom = 2.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ---- Measurements ----

private object MCol {
    val SV = 28.dp
    val SIG = 44.dp
    val CN0 = 38.dp
    val PRR = 56.dp
    val DOP = 56.dp
    val TIME = 52.dp
}

@Composable
internal fun MeasurementsPage(s: GnssMeasurementUiState, onFullTracking: (Boolean) -> Unit) {
    val e = s.latest
    var open by rememberSaveable { mutableStateOf(setOf<String>()) }
    val body = MaterialTheme.typography.bodySmall
    val head = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val list = remember(e) { e?.measurements.orEmpty().sortedByDescending { it.cn0DbHz } }
    LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Full tracking", style = MaterialTheme.typography.titleSmall)
                    Muted(
                        "No duty cycling: every signal all the time, more battery. Off when you leave this page. " +
                            "Platform reports: ${when (e?.isFullTracking) { true -> "on"; false -> "off"; null -> MISSING }}",
                    )
                }
                Switch(s.fullTrackingRequested, onFullTracking, enabled = s.running)
            }
            ValueRow("Events", "${s.events}" + (s.eventsPerSecond?.let { " · ${fmt(it, 1)}/s" } ?: ""))
            ValueRow("Signals", e?.measurements?.size?.toString() ?: MISSING)
            s.message?.let { Text(it, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            if (s.running && e == null) Muted("Waiting for the first measurement event…", Modifier.padding(vertical = 6.dp))
        }
        if (e != null) {
            item {
                var clockOpen by rememberSaveable { mutableStateOf(false) }
                SectionTitle("Receiver clock")
                if (clockOpen) RowsWithEmpty(GnssRawRows.clockRows(e.clock), "clock") else {
                    val b = e.clock.biasNs?.let { "${fmt(it, 1)} ns" } ?: MISSING
                    val d = e.clock.driftNsPerS?.let { "${fmt(it, 1)} ns/s" } ?: MISSING
                    ValueRow("Bias / drift", "$b · $d")
                }
                TextButton(onClick = { clockOpen = !clockOpen }) { Text(if (clockOpen) "Less clock detail" else "All clock values") }
                SectionTitle("Automatic gain control", top = 4.dp)
                if (e.agcs.isEmpty()) Muted("— (not reported; needs Android API 33 and chip support)")
                e.agcs.sortedWith(compareBy({ it.constellationCode }, { -it.carrierFreqHz })).forEach {
                    ValueRow(GnssRawRows.agcLabel(it), "${fmt(it.levelDb, 1)} dB")
                }
                SectionTitle("Signals")
                Muted("Tap a row for every raw value. Doppler is derived from the pseudorange rate.")
                MRow(
                    { Text("System", style = head, color = muted) },
                    "SV", "Signal", "C/N0", "PRR m/s", "Dopp Hz", "Sync", head, muted,
                )
                HorizontalDivider()
            }
            items(list, key = { "${it.constellationCode}-${it.svid}-${it.carrierFreqHz}-${it.codeType}" }) { m ->
                val k = "${m.constellationCode}-${m.svid}-${m.carrierFreqHz}-${m.codeType}"
                val full = GnssRawLabels.hasFullTime(m.constellation, m.state)
                Column(Modifier.fillMaxWidth().clickable { open = if (k in open) open - k else open + k }) {
                    MRow(
                        {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(8.dp).background(constellationColor(m.constellation), MaterialTheme.shapes.extraSmall))
                                Text(m.constellation.label, style = body, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        "${m.svid}", GnssRawRows.signalLabel(m), fmt(m.cn0DbHz, 1), fmt(m.pseudorangeRateMps, 1),
                        fmt(GnssRawMath.dopplerHz(m), 0), GnssRawLabels.timeLevel(m.constellation, m.state), body,
                        if (full) ink else muted,
                    )
                    if (k in open) {
                        Card(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                            Column(Modifier.padding(10.dp)) { RowsWithEmpty(GnssRawRows.measurementRows(m, e.clock), k) }
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Columns", style = MaterialTheme.typography.titleSmall)
                    ValueRow("PRR", "pseudorange rate, m/s (negative = approaching)")
                    ValueRow("Dopp", "Doppler shift, Hz (derived: −PRR × f / c)")
                    ValueRow("Sync", "TOW/TOD = full satellite time, then subframe, bit, code; grey = no full time")
                }
            }
        }
    }
}

@Composable
private fun MRow(
    system: @Composable () -> Unit, sv: String, sig: String, cn0: String, prr: String, dop: String, sync: String,
    style: TextStyle, color: Color,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { system() }
        MCell(sv, MCol.SV, style, color)
        MCell(sig, MCol.SIG, style, color, TextAlign.Center)
        MCell(cn0, MCol.CN0, style, color)
        MCell(prr, MCol.PRR, style, color)
        MCell(dop, MCol.DOP, style, color)
        MCell(sync, MCol.TIME, style, color, TextAlign.Center)
    }
}

@Composable
private fun MCell(text: String, w: Dp, style: TextStyle, color: Color, align: TextAlign = TextAlign.End) =
    Text(text, Modifier.width(w), style = style, color = color, textAlign = align, maxLines = 1, overflow = TextOverflow.Clip)

// ---- Messages (NMEA | navigation messages) ----

@Composable
internal fun MessagesPage(
    nmea: GnssStreamController.Ui<NmeaView>,
    nav: GnssStreamController.Ui<NavView>,
    showNav: Boolean,
    onShowNav: (Boolean) -> Unit,
    navSupportedByCaps: Boolean?,
    navCut: (@Composable () -> Unit)? = null,
) {
    var paused by rememberSaveable { mutableStateOf(false) }
    var frozenNmea by remember { mutableStateOf<NmeaView?>(null) }
    var frozenNav by remember { mutableStateOf<NavView?>(null) }
    val n = if (paused) frozenNmea ?: nmea.data else nmea.data
    val v = if (paused) frozenNav ?: nav.data else nav.data
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    var openNav by rememberSaveable { mutableStateOf<Int?>(null) }

    LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !showNav, onClick = { onShowNav(false) }, label = { Text("NMEA") })
                FilterChip(selected = showNav, onClick = { onShowNav(true) }, label = { Text("Navigation") })
                Box(Modifier.weight(1f))
                OutlinedButton(onClick = {
                    paused = !paused
                    if (paused) { frozenNmea = nmea.data; frozenNav = nav.data }
                }) { Text(if (paused) "Resume" else "Pause") }
            }
        }
        if (!showNav) {
            item {
                nmea.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                ValueRow("Sentences", "${n.total}" + if (n.badChecksums > 0) " · ${n.badChecksums} bad checksum" else "")
                SectionTitle("Per sentence type")
                if (n.counts.isEmpty()) Muted(if (nmea.running) "Waiting for the first sentence…" else "—")
                n.counts.forEach { (k, c) -> ValueRow(k, "$c") }
                SectionTitle("Newest first (last ${n.recent.size})")
                Muted("Raw text as the chip sent it. Shared dumps hide the position fields.")
            }
            items(n.recent.asReversed()) { s ->
                Text(s.text.trim(), Modifier.padding(vertical = 2.dp), style = mono, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        } else if (navCut != null) {
            // The capability check cut navigation messages: the callback is never registered.
            item { navCut() }
        } else {
            item {
                if (navSupportedByCaps == false) {
                    Muted("This phone's GNSS capabilities say it gives no navigation messages, so this list may stay empty.")
                }
                nav.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                ValueRow("Messages", "${v.total}" + if (v.unverified > 0) " · ${v.unverified} without parity check" else "")
                SectionTitle("Per type")
                if (v.counts.isEmpty()) Muted(if (nav.running) "Waiting for the first message (GPS subframes come every 6 s)…" else "—")
                v.counts.forEach { (t, c) -> ValueRow(NavMessageLabels.type(t), "$c") }
                SectionTitle("Newest first (last ${v.recent.size})")
                Muted("Tap a message for its raw bytes. TOW is decoded from the GPS HOW word (derived).")
            }
            items(v.recent.asReversed()) { m ->
                val key = System.identityHashCode(m)
                Column(Modifier.fillMaxWidth().clickable { openNav = if (openNav == key) null else key }.padding(vertical = 3.dp)) {
                    val h = GpsLnav.header(m)
                    Text(
                        "${NavMessageLabels.type(m.type)} · SV ${m.svid} · msg ${m.messageId}/${m.submessageId}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Muted(
                        NavMessageLabels.status(m.status) + " · ${m.data.size} bytes" +
                            (h?.let { " · subframe ${it.subframeId}, TOW ${it.towSeconds} s (derived)" + if (!it.preambleOk) ", no preamble" else "" } ?: ""),
                    )
                    if (openNav == key) Text(NavMessageLabels.hex(m.data).chunked(8).joinToString(" "), style = mono)
                }
            }
        }
    }
}

/** Fix page block: what the chip itself reports about the fix in NMEA (GSA mode + DOPs, GGA quality). */
@Composable
internal fun NmeaFixRows(f: NmeaFixInfo, nowNs: Long) {
    SectionTitle("Fix state from the chip (NMEA)")
    val gsaFresh = f.gsaElapsedNs?.let { nowNs - it <= NmeaFixInfo.FRESH_NS } == true
    val ggaFresh = f.ggaElapsedNs?.let { nowNs - it <= NmeaFixInfo.FRESH_NS } == true
    ValueRow("Fix type (GSA)", f.fixTypeLabel(nowNs) ?: MISSING)
    ValueRow("PDOP / HDOP / VDOP", if (gsaFresh) "${fmt(f.pdop, 1)} / ${fmt(f.hdop, 1)} / ${fmt(f.vdop, 1)}" else MISSING)
    ValueRow("Quality (GGA)", if (ggaFresh) Nmea.ggaQualityLabel(f.ggaQuality) ?: MISSING else MISSING)
    ValueRow("Satellites in use (GGA)", if (ggaFresh) f.ggaSatellites?.toString() ?: MISSING else MISSING)
}

// ---- Phone ----

@Composable
internal fun GnssPhonePage(info: GnssPhoneInfo?, listenerAntennas: List<GnssAntenna>?) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp)) {
        if (info == null) { Muted("Reading this phone's GNSS info…"); return@Column }
        SectionTitle("GNSS chip", top = 0.dp)
        ValueRow("Hardware model", info.hardwareModel ?: MISSING)
        ValueRow("Hardware year", info.hardwareYear?.toString() ?: MISSING)
        SectionTitle("Capabilities")
        info.capabilities.forEach { ValueRow(it.name, GnssRawRows.capabilityValue(it.value, it.sinceApi, it.code)) }
        SectionTitle("Signal types")
        if (info.signalTypes.isEmpty()) Muted("— (not reported; needs Android API 34)")
        info.signalTypes.sortedWith(compareBy({ it.constellationCode }, { -it.carrierFreqHz })).forEach {
            val c = Constellation.fromCode(it.constellationCode)
            ValueRow(c.label, "${fmt(it.carrierFreqHz / 1e6, 3)} MHz · code ${it.codeType}")
        }
        SectionTitle("Antenna info")
        val antennas = listenerAntennas ?: info.antennas
        if (antennas == null) Muted("— (not reported by this phone)")
        else if (antennas.isEmpty()) Muted("The phone reported an empty antenna list.")
        antennas.orEmpty().forEachIndexed { i, a ->
            Text("Antenna ${i + 1}", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
            RowsWithEmpty(GnssRawRows.antennaRows(a), "antenna-$i")
        }
    }
}

// ---- Maps link (Fix page) ----

@Composable
internal fun MapsLinkCard(best: GnssFixReading?, nowNs: Long) {
    val context = LocalContext.current
    val ageS = best?.let { (nowNs - it.fixElapsedNs) / 1e9 }
    val usable = best != null && ageS != null && ageS * 1e9 <= MapsLink.WINDOW_NS
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Google Maps link", style = MaterialTheme.typography.titleSmall)
            Muted(
                if (usable) "Most accurate fix of the last 10 s: ±${best!!.horizontalAccuracyM?.let { fmt(it.toDouble(), 1) } ?: MISSING} m, " +
                    "${fmt(ageS, 0)} s old. Go outside for the best accuracy."
                else "Needs a GPS fix from the last 10 s.",
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = usable, onClick = {
                    val url = MapsLink.url(best!!)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, url)
                    }
                    context.startActivity(Intent.createChooser(send, "Share location link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Share") }
                OutlinedButton(enabled = usable, onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Location link", MapsLink.url(best!!)))
                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy") }
            }
        }
    }
}
