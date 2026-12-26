package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.Rat

enum class Quality { EXCELLENT, GOOD, FAIR, POOR }

enum class MetricKind(val unit: String) {
    RSRP("dBm"), RSRQ("dB"), SINR("dB"), GSM_RSSI("dBm"), RSCP("dBm"), ECNO("dB"),

    /** 5G SS-RSRP / SS-RSRQ / SS-SINR: own thresholds since build 23a (same defaults as LTE). */
    NR_RSRP("dBm"), NR_RSRQ("dB"), NR_SINR("dB"),
}

data class MetricValue(val kind: MetricKind, val value: Double)

/** Lower bounds, inclusive: value >= excellent -> EXCELLENT, else >= good -> GOOD, else >= fair -> FAIR, else POOR. */
data class Thresholds(val excellent: Double, val good: Double, val fair: Double) {
    init { require(excellent > good && good > fair) { "Thresholds must be strictly decreasing" } }

    fun classify(value: Double): Quality = when {
        value >= excellent -> Quality.EXCELLENT
        value >= good -> Quality.GOOD
        value >= fair -> Quality.FAIR
        else -> Quality.POOR
    }
}

/** Quality classes from 03-cellular.md. The map is the editable part; defaults are the spec table. */
class QualityTable(private val table: Map<MetricKind, Thresholds> = DEFAULTS) {
    fun thresholds(kind: MetricKind): Thresholds = table.getValue(kind)
    fun classify(metric: MetricValue): Quality = thresholds(metric.kind).classify(metric.value)
    fun withThresholds(kind: MetricKind, t: Thresholds) = QualityTable(table + (kind to t))

    companion object {
        val DEFAULTS: Map<MetricKind, Thresholds> = mapOf(
            MetricKind.RSRP to Thresholds(-80.0, -90.0, -100.0),
            MetricKind.RSRQ to Thresholds(-10.0, -15.0, -20.0),
            MetricKind.SINR to Thresholds(20.0, 13.0, 0.0),
            MetricKind.GSM_RSSI to Thresholds(-70.0, -85.0, -100.0),
            MetricKind.RSCP to Thresholds(-75.0, -85.0, -100.0),
            MetricKind.ECNO to Thresholds(-6.0, -10.0, -14.0),
            MetricKind.NR_RSRP to Thresholds(-80.0, -90.0, -100.0),
            MetricKind.NR_RSRQ to Thresholds(-10.0, -15.0, -20.0),
            MetricKind.NR_SINR to Thresholds(20.0, 13.0, 0.0),
        )
    }
}

/**
 * Ranges a real measurement can have. A value outside them (for example WCDMA RSCP of -24 dBm together with Ec/No 0 dB
 * on several cells at once, which the S24 reports for some neighbors) is a placeholder, not a measurement, so the UI
 * shows it as "not plausible" instead of classing it as Excellent.
 */
object Plausibility {
    private val ranges: Map<MetricKind, ClosedFloatingPointRange<Double>> = mapOf(
        MetricKind.RSRP to -144.0..-44.0,
        MetricKind.RSRQ to -43.0..20.0,
        MetricKind.SINR to -23.0..40.0,
        MetricKind.GSM_RSSI to -113.0..-51.0,
        MetricKind.RSCP to -120.0..-25.0,
        MetricKind.ECNO to -24.0..0.0,
        MetricKind.NR_RSRP to -144.0..-44.0,
        MetricKind.NR_RSRQ to -43.0..20.0,
        MetricKind.NR_SINR to -23.0..40.0,
    )

    fun range(kind: MetricKind): ClosedFloatingPointRange<Double> = ranges.getValue(kind)

    fun isPlausible(m: MetricValue): Boolean = m.value in ranges.getValue(m.kind)
}

/** Primary and secondary metric per RAT (03-cellular.md). Used for sparklines, sorting and survey ranking. */
object Metrics {
    /** NR -> SS-RSRP, LTE -> RSRP, WCDMA -> RSCP, GSM -> RSSI. Null when the radio did not report it. */
    fun primary(rat: Rat, s: CellSignal): MetricValue? = when (rat) {
        Rat.NR -> s.rsrpDbm?.let { MetricValue(MetricKind.NR_RSRP, it.value.toDouble()) }
        Rat.LTE -> s.rsrpDbm?.let { MetricValue(MetricKind.RSRP, it.value.toDouble()) }
        Rat.UMTS -> s.rscpDbm?.let { MetricValue(MetricKind.RSCP, it.value.toDouble()) }
        Rat.GSM -> s.rssiDbm?.let { MetricValue(MetricKind.GSM_RSSI, it.value.toDouble()) }
    }

    /** Tie-break order: NR -> SS-SINR, LTE -> RSRQ then SINR, WCDMA -> Ec/No, GSM -> none. */
    fun secondary(rat: Rat, s: CellSignal): List<MetricValue> = when (rat) {
        Rat.NR -> listOfNotNull(s.sinrDb?.let { MetricValue(MetricKind.NR_SINR, it.value) })
        Rat.LTE -> listOfNotNull(
            s.rsrqDb?.let { MetricValue(MetricKind.RSRQ, it.value) },
            s.sinrDb?.let { MetricValue(MetricKind.SINR, it.value) },
        )
        Rat.UMTS -> listOfNotNull(s.ecNoDb?.let { MetricValue(MetricKind.ECNO, it.value) })
        Rat.GSM -> emptyList()
    }
}
