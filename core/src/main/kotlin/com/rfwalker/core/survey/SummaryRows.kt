package com.rfwalker.core.survey

import com.rfwalker.core.cellular.MetricValue
import com.rfwalker.core.cellular.Plausibility
import com.rfwalker.core.cellular.headline
import com.rfwalker.core.gnss.GnssSummary
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading

/**
 * One value for the `reading` table and the statistics. Unit and RAT come from [metric]. [simSlot] is the physical
 * slot index (0 or 1) for cellular rows, null otherwise. [measuredElapsedNs] is when the platform measured the value,
 * when it says so.
 */
data class SummaryRow(
    val target: TargetKey,
    val metric: SurveyMetric,
    val value: Double,
    val simSlot: Int?,
    val measuredElapsedNs: Long?,
)

/** Turns one batch of raw readings into summary rows. Never invents a value: a missing value gives no row. */
object SummaryRows {

    /**
     * The headline cell's primary + secondary metrics; in 5G NSA (headline NR, a registered LTE cell present) also the
     * LTE anchor's. A value outside `Plausibility` gives no row, and an implausible primary drops that cell entirely
     * (the S24 reports RSCP -24 / Ec/No 0 placeholder pairs). No headline (no service) gives no row.
     */
    fun cellular(r: SimCellReading): List<SummaryRow> {
        if (r.slotIndex != 0 && r.slotIndex != 1) return emptyList()
        val h = r.headline() ?: return emptyList()
        val target = TargetKey.CellSim(r.slotIndex + 1)
        val registered = r.cells.filter { it.isRegistered }
        val headMeasured = if (h.fromSignalStrength) null
        else registered.firstOrNull { it.identity.rat == h.rat }?.measuredElapsedNs
        val out = cellRows(target, r.slotIndex, h.rat, h.signal, headMeasured).toMutableList()
        if (h.rat == Rat.NR) {
            registered.firstOrNull { it.identity.rat == Rat.LTE }?.let { lte ->
                out += cellRows(target, r.slotIndex, Rat.LTE, lte.signal, lte.measuredElapsedNs)
            }
        }
        return out
    }

    private fun cellRows(target: TargetKey, slot: Int, rat: Rat, s: CellSignal, measured: Long?): List<SummaryRow> {
        val primary = SurveyMetric.primaryFor(rat)
        val primaryValue = valueOf(primary, s)
        if (primaryValue != null && !plausible(primary, primaryValue)) return emptyList()
        return (listOf(primary) + SurveyMetric.secondaryFor(rat)).mapNotNull { m ->
            valueOf(m, s)?.takeIf { plausible(m, it) }?.let { SummaryRow(target, m, it, slot, measured) }
        }
    }

    private fun valueOf(m: SurveyMetric, s: CellSignal): Double? = when (m) {
        SurveyMetric.NR_SS_RSRP, SurveyMetric.LTE_RSRP -> s.rsrpDbm?.value?.toDouble()
        SurveyMetric.NR_SS_RSRQ, SurveyMetric.LTE_RSRQ -> s.rsrqDb?.value
        SurveyMetric.NR_SS_SINR, SurveyMetric.LTE_SINR -> s.sinrDb?.value
        SurveyMetric.UMTS_RSCP -> s.rscpDbm?.value?.toDouble()
        SurveyMetric.UMTS_ECNO -> s.ecNoDb?.value
        SurveyMetric.GSM_RSSI -> s.rssiDbm?.value?.toDouble()
        else -> null
    }

    private fun plausible(m: SurveyMetric, v: Double): Boolean =
        m.metricKind()?.let { Plausibility.isPlausible(MetricValue(it, v)) } ?: true

    /** The connected link's RSSI, and the strongest BSSID's RSSI of each watched SSID in this scan. */
    fun wifi(items: List<WifiReading>, watchedSsids: Set<String>): List<SummaryRow> {
        val out = ArrayList<SummaryRow>()
        items.filterIsInstance<WifiLinkReading>().forEach {
            out += SummaryRow(TargetKey.WifiConnected, SurveyMetric.WIFI_RSSI, it.rssiDbm.value.toDouble(), null, null)
        }
        items.filterIsInstance<WifiApReading>()
            .filter { !it.ssid.isNullOrBlank() && it.ssid in watchedSsids }
            .groupBy { it.ssid!! }
            .forEach { (ssid, aps) ->
                val best = aps.maxBy { it.rssiDbm.value }
                out += SummaryRow(
                    TargetKey.WifiSsid(ssid), SurveyMetric.WIFI_RSSI, best.rssiDbm.value.toDouble(), null,
                    best.scanTimestampUs?.times(1000),
                )
            }
        return out
    }

    /**
     * Top-4 C/N0 (when there is one) and satellites used. A batch without any satellite status gives no row (no
     * "0 used" invented before the first status). Never a position.
     */
    fun gnss(items: List<GnssReading>, nowElapsedNs: Long): List<SummaryRow> {
        val sats = items.filterIsInstance<GnssSatReading>()
        if (sats.isEmpty()) return emptyList()
        val summary = GnssSummary.of(sats, items.filterIsInstance<GnssFixReading>().lastOrNull(), nowElapsedNs)
        return listOfNotNull(
            summary.top4Cn0DbHz?.let { SummaryRow(TargetKey.Gnss, SurveyMetric.GNSS_TOP4_CN0, it, null, null) },
            SummaryRow(TargetKey.Gnss, SurveyMetric.GNSS_USED, summary.satsUsed.toDouble(), null, null),
        )
    }

    /**
     * For each target address (case-insensitive), the latest advert of the batch that has an RSSI (127 = not
     * available arrives as null and is never a value).
     */
    fun ble(items: List<BtReading>, targets: Set<String>): List<SummaryRow> {
        val wanted = targets.map { it.uppercase() }.toSet()
        return items.filterIsInstance<BleAdvReading>()
            .filter { it.address.uppercase() in wanted && it.rssiDbm != null }
            .groupBy { it.address.uppercase() }
            .map { (address, adverts) ->
                val latest = adverts.maxBy { it.timestampNs }
                SummaryRow(TargetKey.Ble(address), SurveyMetric.BLE_RSSI, latest.rssiDbm!!.value.toDouble(), null, latest.timestampNs)
            }
    }
}
