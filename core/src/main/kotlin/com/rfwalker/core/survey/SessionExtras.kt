package com.rfwalker.core.survey

import com.rfwalker.core.cellular.detailsTarget
import com.rfwalker.core.cellular.headline
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading

/**
 * One cellular sample of one SIM for the session extras. [rat] null = no service. The identity is the headline cell's,
 * or the registered LTE anchor's in 5G NSA (the NR leg has none).
 */
data class CellSample(val elapsedNs: Long, val rat: Rat?, val pci: Int?, val channel: Int?, val cellId: Long?) {
    val inService: Boolean get() = rat != null
    internal val hasIdentity: Boolean get() = pci != null || cellId != null
    /**
     * The serving cell's identity, without the RAT: in 5G NSA the identity is the LTE anchor's, so the NR leg coming
     * and going on the same anchor (a RAT change) is not a handover and not a second cell.
     */
    internal val cellKey: List<Any?> get() = listOf(pci, channel, cellId)

    companion object {
        fun of(r: SimCellReading, elapsedNs: Long): CellSample {
            val h = r.headline() ?: return CellSample(elapsedNs, null, null, null, null)
            val id = r.detailsTarget()?.identity
            return CellSample(elapsedNs, h.rat, id?.pci, id?.channel, id?.cellId)
        }
    }
}

/**
 * Cellular extras of one SIM over a session. [ratSharePct] keys are `NR`, `LTE`, `UMTS`, `GSM` and `NONE` (no service),
 * only those that occurred. A handover is two consecutive in-service samples, both with a PCI or cell ID, whose
 * (PCI, channel, cell ID) differ; a no-service sample in between breaks the pair. A RAT change on the same cell
 * (5G NSA NR leg on/off) is not a handover.
 */
data class CellularExtras(
    val samples: Int,
    val ratSharePct: Map<String, Double>,
    val noServicePct: Double,
    val distinctCells: Int,
    val mostSeenPci: Int?,
    val mostSeenChannel: Int?,
    val handovers: Int,
)

const val NO_SERVICE_KEY = "NONE"

fun cellularExtras(samples: List<CellSample>): CellularExtras {
    val sorted = samples.sortedBy { it.elapsedNs }
    val n = sorted.size
    if (n == 0) return CellularExtras(0, emptyMap(), 0.0, 0, null, null, 0)
    val share = sorted.groupingBy { it.rat?.name ?: NO_SERVICE_KEY }.eachCount()
        .mapValues { (_, c) -> c * 100.0 / n }
    val inService = sorted.filter { it.inService }
    val handovers = sorted.zipWithNext().count { (a, b) ->
        a.inService && b.inService && a.hasIdentity && b.hasIdentity && a.cellKey != b.cellKey
    }
    return CellularExtras(
        samples = n,
        ratSharePct = share,
        noServicePct = share[NO_SERVICE_KEY] ?: 0.0,
        distinctCells = inService.filter { it.hasIdentity }.map { it.cellKey }.distinct().size,
        mostSeenPci = mostCommon(inService.mapNotNull { it.pci }),
        mostSeenChannel = mostCommon(inService.mapNotNull { it.channel }),
        handovers = handovers,
    )
}

/** Most frequent value; ties go to the one seen first. */
private fun <T> mostCommon(values: List<T>): T? =
    values.groupingBy { it }.eachCount().entries.maxByOrNull { it.value }?.key

/** A watched SSID over a session: the BSSID with the highest median RSSI, and how many BSSIDs were seen. */
data class SsidExtras(val bestBssid: String?, val bestMedianDbm: Double?, val bssidsSeen: Int)

/** A BSSID with fewer than [SurveyStats.MIN_N] values can be best only when no BSSID has that many. */
fun ssidExtras(rssiByBssid: Map<String, List<Double>>): SsidExtras {
    val medians = rssiByBssid.mapNotNull { (bssid, v) ->
        val s = SurveyStats.of(v)
        s.median?.let { Triple(bssid, it, s.insufficient) }
    }
    val pool = medians.filter { !it.third }.ifEmpty { medians }
    val best = pool.maxByOrNull { it.second }
    return SsidExtras(best?.first, best?.second, rssiByBssid.size)
}

fun CellularExtras.toJson(): String = JsonText.obj(
    "samples" to samples,
    "ratSharePct" to ratSharePct,
    "noServicePct" to noServicePct,
    "distinctCells" to distinctCells,
    "mostSeenPci" to mostSeenPci,
    "mostSeenChannel" to mostSeenChannel,
    "handovers" to handovers,
)

fun SsidExtras.toJson(): String = JsonText.obj(
    "bestBssid" to bestBssid,
    "bestMedianDbm" to bestMedianDbm,
    "bssidsSeen" to bssidsSeen,
)

/** Reads [CellularExtras.toJson] back; null when the text is not that shape. */
fun cellularExtrasFromJson(json: String): CellularExtras? {
    val m = JsonText.parseObject(json) ?: return null
    if (!m.containsKey("samples") || !m.containsKey("ratSharePct")) return null
    val share = (m["ratSharePct"] as? Map<*, *>)?.entries
        ?.mapNotNull { (k, v) -> (v as? Double)?.let { k.toString() to it } }?.toMap(LinkedHashMap()) ?: return null
    return CellularExtras(
        samples = (m["samples"] as? Double)?.toInt() ?: return null,
        ratSharePct = share,
        noServicePct = m["noServicePct"] as? Double ?: 0.0,
        distinctCells = (m["distinctCells"] as? Double)?.toInt() ?: 0,
        mostSeenPci = (m["mostSeenPci"] as? Double)?.toInt(),
        mostSeenChannel = (m["mostSeenChannel"] as? Double)?.toInt(),
        handovers = (m["handovers"] as? Double)?.toInt() ?: 0,
    )
}

/** Reads [SsidExtras.toJson] back; null when the text is not that shape. */
fun ssidExtrasFromJson(json: String): SsidExtras? {
    val m = JsonText.parseObject(json) ?: return null
    if (!m.containsKey("bssidsSeen")) return null
    return SsidExtras(
        bestBssid = m["bestBssid"] as? String,
        bestMedianDbm = m["bestMedianDbm"] as? Double,
        bssidsSeen = (m["bssidsSeen"] as? Double)?.toInt() ?: return null,
    )
}
