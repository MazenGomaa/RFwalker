package com.rfwalker.core.track

import com.rfwalker.core.ble.BleIdentify
import com.rfwalker.core.cellular.ChannelLabels
import com.rfwalker.core.cellular.Metrics
import com.rfwalker.core.cellular.Plausibility
import com.rfwalker.core.cellular.SignalExtras
import com.rfwalker.core.gnss.GnssBands
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.wifi.WifiChannels
import com.rfwalker.core.wifi.isHiddenSsid

/**
 * The tracked target's current value: [raw] in the target's unit, [measuredNs] when the platform measured it
 * (elapsed realtime ns), a title [label] and a [detail] line.
 */
data class TrackValue(val raw: Double, val measuredNs: Long, val label: String, val detail: String)

/** Finds a target's value in one source batch. Null when the target is absent or its value is missing/implausible. */
object TrackPick {
    /** The connected link (1 Hz) wins when its BSSID matches; else the newest scan result for the BSSID. */
    fun wifi(t: TrackTarget.WifiAp, items: List<WifiReading>, batchNs: Long): TrackValue? {
        items.filterIsInstance<WifiLinkReading>().firstOrNull { it.bssid?.lowercase() == t.bssid }?.let { l ->
            return TrackValue(l.rssiDbm.value.toDouble(), batchNs, wifiLabel(l.ssid, l.freqMhz?.value, "connected"), t.bssid)
        }
        val ap = items.filterIsInstance<WifiApReading>().filter { it.bssid.lowercase() == t.bssid }
            .maxByOrNull { it.scanTimestampUs ?: Long.MIN_VALUE } ?: return null
        val measured = ap.scanTimestampUs?.times(1000) ?: batchNs
        return TrackValue(ap.rssiDbm.value.toDouble(), measured, wifiLabel(ap.ssid, ap.freqMhz.value, null), t.bssid)
    }

    private fun wifiLabel(ssid: String?, freqMhz: Double?, extra: String?): String = listOfNotNull(
        if (isHiddenSsid(ssid)) "<hidden>" else ssid,
        freqMhz?.let { WifiChannels.channelOf(it.toInt()) }?.let { "ch $it" },
        extra,
    ).joinToString(" · ")

    /**
     * SIM = slot index + 1. RAT + channel + PCI must match, or RAT + channel + cell ID when the target has no PCI.
     * The value is the RAT's primary metric; a cell without a measurement time or with an implausible value is null.
     */
    fun cell(t: TrackTarget.Cell, readings: List<SimCellReading>): TrackValue? {
        val r = readings.firstOrNull { it.slotIndex + 1 == t.simNumber } ?: return null
        val o = r.cells.filter { c ->
            val id = c.identity
            id.rat == t.rat && id.channel == t.channel &&
                if (t.pci != null) id.pci == t.pci else (id.pci == null && id.cellId == t.cellId)
        }.maxByOrNull { (if (it.isRegistered) 1L shl 62 else 0L) + (it.measuredElapsedNs ?: 0L) } ?: return null
        val measured = o.measuredElapsedNs ?: return null
        val m = Metrics.primary(t.rat, o.signal)?.takeIf { Plausibility.isPlausible(it) } ?: return null
        val ch = ChannelLabels.summarize(o.identity, r.simPlmn?.mcc)
        val idPart = when {
            t.pci != null -> "${if (t.rat == Rat.UMTS) "PSC" else "PCI"} ${t.pci}"
            t.cellId != null -> "CID ${t.cellId}"
            else -> null
        }
        val label = listOfNotNull(
            listOfNotNull(t.rat.label(), idPart).joinToString(" "),
            t.channel?.let { "${ch.channelName} $it" },
            when {
                o.connectionStatus == SignalExtras.CONNECTION_SECONDARY -> "secondary serving (CA)"
                o.isRegistered -> "serving"
                else -> "neighbour"
            },
        ).joinToString(" · ")
        val detail = listOfNotNull("SIM ${t.simNumber}", r.carrier, ch.bandLabel, m.kind.name.replace('_', ' ')).joinToString(" · ")
        return TrackValue(m.value, measured, label, detail)
    }

    private fun Rat.label() = when (this) { Rat.GSM -> "GSM"; Rat.UMTS -> "WCDMA"; Rat.LTE -> "LTE"; Rat.NR -> "NR" }

    /** Constellation code + svid + band group; the measurement time is the batch time (GnssStatus has none). */
    fun gnss(t: TrackTarget.GnssSat, items: List<GnssReading>, batchNs: Long): TrackValue? {
        val s = items.filterIsInstance<GnssSatReading>().firstOrNull {
            it.constellationCode == t.constellationCode && it.svid == t.svid && GnssBands.of(it.carrierFreqHz) == t.band
        } ?: return null
        val cn0 = s.cn0DbHz?.value ?: return null
        val signal = GnssBands.signalName(s.constellation, s.carrierFreqHz) ?: t.band.name
        val el = s.elevationDeg?.let { "el ${it.toInt()}°" } ?: "el —"
        val label = "${s.constellation.label} ${s.svid} $signal · $el"
        val detail = listOfNotNull(
            s.azimuthDeg?.let { "az ${it.toInt()}°" },
            if (s.usedInFix) "used in fix" else "not used in fix",
        ).joinToString(" · ")
        return TrackValue(cn0, batchNs, label, detail)
    }

    /**
     * Newest advert of the address (case-insensitive) that has an RSSI (127 = not available is skipped). Label =
     * advertised or cached name, else what the advert says about the device ([BleIdentify], e.g. "Windows device"),
     * else the address; the detail line is the address.
     */
    fun ble(t: TrackTarget.Ble, adverts: List<BleAdvReading>): TrackValue? {
        val a = adverts.filter { it.address.equals(t.address, ignoreCase = true) && it.rssiDbm != null }
            .maxByOrNull { it.timestampNs } ?: return null
        val name = (a.name ?: a.cachedName)?.takeIf { it.isNotBlank() }
            ?: BleIdentify.of(a, a.manufacturerData.map { it.companyId }, null)?.label
        return TrackValue(a.rssiDbm!!.value.toDouble(), a.timestampNs, name ?: t.address, t.address)
    }
}
