package com.rfwalker.core.survey

import com.rfwalker.core.cellular.MetricKind
import com.rfwalker.core.cellular.MetricValue
import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.cellular.QualityTable
import com.rfwalker.core.model.Rat
import kotlin.math.roundToLong

/** One stored `reading` row, as the flags need it. */
data class FlagSample(val targetKey: String, val metric: String, val value: Double)

/** A warning shown on a session's Summary page. [text] is the exact line the UI shows. */
sealed interface SessionFlag {
    val targetKey: String
    val text: String

    /** More than half of the SIM's primary-metric samples were Poor. */
    data class PoorMostOfTime(override val targetKey: String, val poorPct: Double) : SessionFlag {
        override val text: String get() = "${simLabel(targetKey)} Poor ${pctText(poorPct)} of the time"
    }

    /** The SIM had no service for [pct] % of its samples ([durationS] at one sample per second). */
    data class NoService(override val targetKey: String, val pct: Double, val durationS: Long) : SessionFlag {
        override val text: String get() = "${simLabel(targetKey)} no service ${pctText(pct)} ($durationS s)"
    }

    /** The SIM dropped from 4G/5G to 3G/2G [times] times; the first drop at [firstElapsedNs]. */
    data class FellToLegacy(
        override val targetKey: String,
        val times: Int,
        val firstElapsedNs: Long,
        /** Session start; the text shows the first drop as m:ss from it. */
        val startElapsedNs: Long,
    ) : SessionFlag {
        override val text: String
            get() = "${simLabel(targetKey)} fell to 3G/2G $times× (first at ${mmss(firstElapsedNs - startElapsedNs)})"
    }

    /** The connected Wi-Fi median was below [cutDbm] (the Wi-Fi RSSI Fair cut in force when the summary is shown). */
    data class WeakWifi(override val targetKey: String, val medianDbm: Double, val cutDbm: Double) : SessionFlag {
        override val text: String
            get() = "Wi-Fi median ${minus(medianDbm.roundToLong())} dBm (weaker than ${minus(cutDbm.roundToLong())})"
    }
}

private fun simLabel(targetKey: String): String = targetKey.removePrefix("CELL:")

private fun pctText(pct: Double): String {
    val r = pct.roundToLong()
    return if (r == 0L && pct > 0.0) "<1%" else "$r%"
}

private fun minus(v: Long): String = if (v < 0) "−${-v}" else "$v"

private fun mmss(ns: Long): String {
    val s = (ns / 1_000_000_000L).coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** The quality kind a cellular metric is classed by; null for non-cellular metrics. */
fun SurveyMetric.metricKind(): MetricKind? = when (this) {
    SurveyMetric.NR_SS_RSRP -> MetricKind.NR_RSRP
    SurveyMetric.NR_SS_RSRQ -> MetricKind.NR_RSRQ
    SurveyMetric.NR_SS_SINR -> MetricKind.NR_SINR
    SurveyMetric.LTE_RSRP -> MetricKind.RSRP
    SurveyMetric.LTE_RSRQ -> MetricKind.RSRQ
    SurveyMetric.LTE_SINR -> MetricKind.SINR
    SurveyMetric.UMTS_RSCP -> MetricKind.RSCP
    SurveyMetric.UMTS_ECNO -> MetricKind.ECNO
    SurveyMetric.GSM_RSSI -> MetricKind.GSM_RSSI
    else -> null
}

object Flags {
    private val modern = setOf(Rat.LTE, Rat.NR)
    private val legacy = setOf(Rat.UMTS, Rat.GSM)

    /**
     * Flags of one session, ordered SIM1, SIM2, Wi-Fi. [cellSamples] is keyed by SIM number (one sample per second
     * since build 18b, so a count of samples is a duration in seconds).
     */
    fun of(
        readings: List<FlagSample>,
        cellSamples: Map<Int, List<CellSample>>,
        wifiMedianDbm: Double?,
        /** Wi-Fi is weak when its median is strictly below this cut (the Wi-Fi RSSI Fair cut). */
        weakWifiBelowDbm: Double,
        startElapsedNs: Long,
        quality: QualityTable,
    ): List<SessionFlag> {
        val out = mutableListOf<SessionFlag>()
        for (sim in 1..2) {
            val key = TargetKey.CellSim(sim).text
            poor(key, readings, quality)?.let(out::add)
            val samples = cellSamples[sim].orEmpty().sortedBy { it.elapsedNs }
            noService(key, samples)?.let(out::add)
            fell(key, samples, startElapsedNs)?.let(out::add)
        }
        if (wifiMedianDbm != null && wifiMedianDbm < weakWifiBelowDbm) {
            out += SessionFlag.WeakWifi(TargetKey.WifiConnected.text, wifiMedianDbm, weakWifiBelowDbm)
        }
        return out
    }

    private fun poor(key: String, readings: List<FlagSample>, quality: QualityTable): SessionFlag? {
        val classes = readings.filter { it.targetKey == key }.mapNotNull { r ->
            val m = SurveyMetric.fromCode(r.metric) ?: return@mapNotNull null
            val rat = m.rat ?: return@mapNotNull null
            if (SurveyMetric.primaryFor(rat) != m) return@mapNotNull null
            val kind = m.metricKind() ?: return@mapNotNull null
            quality.classify(MetricValue(kind, r.value))
        }
        if (classes.isEmpty()) return null
        val pct = classes.count { it == Quality.POOR } * 100.0 / classes.size
        return if (pct > 50.0) SessionFlag.PoorMostOfTime(key, pct) else null
    }

    private fun noService(key: String, samples: List<CellSample>): SessionFlag? {
        if (samples.isEmpty()) return null
        val none = samples.count { it.rat == null }
        if (none == 0) return null
        return SessionFlag.NoService(key, none * 100.0 / samples.size, none.toLong())
    }

    /** A fall = a 3G/2G sample whose last in-service RAT before it was 4G/5G (a no-service gap in between still counts). */
    private fun fell(key: String, samples: List<CellSample>, startElapsedNs: Long): SessionFlag? {
        var last: Rat? = null
        var times = 0
        var first = 0L
        for (s in samples) {
            val rat = s.rat ?: continue
            if (rat in legacy && last in modern) {
                if (times == 0) first = s.elapsedNs
                times++
            }
            last = rat
        }
        if (times == 0) return null
        return SessionFlag.FellToLegacy(key, times, first, startElapsedNs)
    }
}
