package com.rfwalker.core.wifi

import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading

data class RssiPoint(val elapsedNs: Long, val rssiDbm: Int)

/**
 * One AP as the live list shows it. [missingForSec] is null while the AP was in the newest scan, otherwise how
 * long ago it was last in a scan (the row is then grey and says "not seen for N s").
 */
data class ApEntry(
    val latest: WifiApReading,
    val history: List<RssiPoint>,
    val missingForSec: Int?,
)

data class RoamEvent(val ssid: String, val fromBssid: String, val toBssid: String, val rssiDbm: Int)

object WifiRoam {
    /** A roam is a BSSID change while the SSID stays the same. Hidden/unknown SSIDs never count. */
    fun detect(prev: WifiLinkReading?, cur: WifiLinkReading?): RoamEvent? {
        if (prev == null || cur == null) return null
        val ssid = cur.ssid ?: return null
        if (ssid != prev.ssid) return null
        val from = prev.bssid ?: return null
        val to = cur.bssid ?: return null
        return if (from != to) RoamEvent(ssid, from, to, cur.rssiDbm.value) else null
    }
}

/**
 * Turns scan batches into the live AP list (04-wifi.md): last [historyNs] of RSSI per AP, and an AP that is
 * missing from the newest scan stays for [keepMissingNs], then drops off. Not thread-safe; use from one place.
 * An AP's history gets a point only when the platform's own scan timestamp changed, so a cached result that is
 * delivered twice does not draw a second point.
 */
class WifiAggregator(
    private val historyNs: Long = 300_000_000_000L,
    private val keepMissingNs: Long = 60_000_000_000L,
) {
    private class Slot(var latest: WifiApReading, var seenBatchNs: Long) {
        val history = ArrayDeque<RssiPoint>()
        var lastStampUs: Long? = null
    }

    private val slots = LinkedHashMap<String, Slot>()
    private var newestBatchNs: Long? = null

    fun onScan(batchElapsedNs: Long, aps: List<WifiApReading>) {
        newestBatchNs = batchElapsedNs
        for (ap in aps) {
            val slot = slots.getOrPut(ap.bssid) { Slot(ap, batchElapsedNs) }
            slot.latest = ap
            slot.seenBatchNs = batchElapsedNs
            val stamp = ap.scanTimestampUs
            if (stamp == null || stamp != slot.lastStampUs) {
                slot.history.addLast(RssiPoint(batchElapsedNs, ap.rssiDbm.value))
                slot.lastStampUs = stamp
            }
            while (slot.history.isNotEmpty() && batchElapsedNs - slot.history.first().elapsedNs > historyNs) {
                slot.history.removeFirst()
            }
        }
        prune(batchElapsedNs)
    }

    private fun prune(nowNs: Long) {
        slots.entries.removeAll { nowNs - it.value.seenBatchNs > keepMissingNs }
    }

    /** The list to show at [nowNs]. APs missing longer than the keep time are removed for good. */
    fun entries(nowNs: Long): List<ApEntry> {
        prune(nowNs)
        val newest = newestBatchNs
        return slots.values.map { s ->
            val missing = newest != null && s.seenBatchNs < newest
            ApEntry(
                latest = s.latest,
                history = s.history.toList(),
                missingForSec = if (missing) ((nowNs - s.seenBatchNs) / 1_000_000_000L).toInt().coerceAtLeast(0) else null,
            )
        }
    }

    fun clear() { slots.clear(); newestBatchNs = null }
}
