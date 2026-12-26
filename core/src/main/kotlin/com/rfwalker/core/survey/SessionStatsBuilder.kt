package com.rfwalker.core.survey

/** One stored `reading` row as the statistics need it. [unit] is the metric's unit as stored. */
data class StatInput(val targetKey: String, val metric: String, val unit: String, val value: Double)

/** One stored `wifi_ap` row of a watched SSID. */
data class SsidBssidRssi(val ssid: String, val bssid: String, val rssiDbm: Double)

/** One `metric_stat` row to store. An [EXTRAS_METRIC] row has an empty [summary] except `n`, and an [extraJson]. */
data class StatRow(
    val targetKey: String,
    val metric: String,
    val unit: String,
    val summary: StatSummary,
    val extraJson: String?,
)

/**
 * Sample spacing of one series: [maxGapS] the longest interval between consecutive samples, [medianIntervalS] the
 * typical one; both null with fewer than 2 samples. Intervals that overlap a paused range are skipped (paused time
 * stores nothing by design, so it is not a gap).
 */
data class GapStats(val samples: Int, val maxGapS: Double?, val medianIntervalS: Double?)

/** [elapsedNs] sample times; [paused] pause → resume elapsed-realtime ranges. */
fun sampleGaps(elapsedNs: List<Long>, paused: List<LongRange>): GapStats {
    val t = elapsedNs.sorted()
    val intervalsS = t.zipWithNext()
        .filter { (a, b) -> paused.none { p -> a <= p.last && b >= p.first } }
        .map { (a, b) -> (b - a) / 1e9 }
    if (intervalsS.isEmpty()) return GapStats(t.size, null, null)
    return GapStats(t.size, intervalsS.max(), SurveyStats.percentile(intervalsS.sorted(), 0.5))
}

/** Statistics computed at the end of a session (both kinds), from what was stored. Pure. */
object SessionStatsBuilder {
    private val EMPTY = SurveyStats.of(emptyList())

    /**
     * One row per (targetKey, metric) of [readings]; per SIM number (1 or 2) with at least one sample a cellular
     * extras row for `CELL:SIM<n>`; per watched SSID with rows an SSID extras row. Sorted by targetKey, then metric.
     */
    fun build(
        readings: List<StatInput>,
        cellSamples: Map<Int, List<CellSample>>,
        watchedSsidAps: List<SsidBssidRssi>,
    ): List<StatRow> {
        val out = ArrayList<StatRow>()
        readings.groupBy { it.targetKey to it.metric }.forEach { (key, rows) ->
            out += StatRow(key.first, key.second, rows.first().unit, SurveyStats.of(rows.map { it.value }), null)
        }
        cellSamples.forEach { (sim, samples) ->
            if (samples.isEmpty()) return@forEach
            out += StatRow(
                TargetKey.CellSim(sim).text, EXTRAS_METRIC, "", EMPTY.copy(n = samples.size),
                cellularExtras(samples).toJson(),
            )
        }
        watchedSsidAps.filter { it.ssid.isNotBlank() }.groupBy { it.ssid }.forEach { (ssid, aps) ->
            val byBssid = aps.groupBy({ it.bssid }, { it.rssiDbm })
            out += StatRow(
                TargetKey.WifiSsid(ssid).text, EXTRAS_METRIC, "", EMPTY.copy(n = aps.size),
                ssidExtras(byBssid).toJson(),
            )
        }
        return out.sortedWith(compareBy({ it.targetKey }, { it.metric }))
    }
}
