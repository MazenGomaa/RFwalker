package com.rfwalker.app.data

import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.app.settings.ThresholdHolder
import com.rfwalker.core.model.Rat
import com.rfwalker.core.survey.CellularExtras
import com.rfwalker.core.survey.EXTRAS_METRIC
import com.rfwalker.core.survey.FlagSample
import com.rfwalker.core.survey.Flags
import com.rfwalker.core.survey.GapStats
import com.rfwalker.core.survey.NO_SERVICE_KEY
import com.rfwalker.core.survey.RankInput
import com.rfwalker.core.survey.Ranked
import com.rfwalker.core.survey.Ranking
import com.rfwalker.core.survey.RatSpan
import com.rfwalker.core.survey.RatTier
import com.rfwalker.core.survey.SessionFlag
import com.rfwalker.core.survey.SimVersus
import com.rfwalker.core.survey.SimVersusResult
import com.rfwalker.core.survey.SsidExtras
import com.rfwalker.core.survey.StatSummary
import com.rfwalker.core.survey.SurveyMetric
import com.rfwalker.core.survey.TargetKey
import com.rfwalker.core.survey.Timeline
import com.rfwalker.core.survey.TimelineSeries
import com.rfwalker.core.survey.cellularExtrasFromJson
import com.rfwalker.core.survey.measurementGaps
import com.rfwalker.core.survey.ratTierOfShare
import com.rfwalker.core.survey.ssidExtrasFromJson
import com.rfwalker.app.ui.CompareSource
import com.rfwalker.app.ui.SessionDetailSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * One target of one session. [primary] is the metric the target is ranked by (cellular: the primary metric of the
 * most common in-service RAT), [secondary] the first secondary metric of that RAT that has a value, [others] every
 * other stored metric. [tier] is null for non-cellular targets.
 */
data class TargetSummary(
    val key: TargetKey,
    val primary: MetricStatEntity?,
    val secondary: MetricStatEntity?,
    val others: List<MetricStatEntity>,
    val cellular: CellularExtras?,
    val ssid: SsidExtras?,
    val tier: RatTier?,
)

/** Everything the session screen shows. [ratSpans] and [gaps] are keyed by SIM number 1/2. */
data class SessionDetail(
    val session: SessionEntity,
    val targets: List<TargetSummary>,
    val flags: List<SessionFlag>,
    val series: List<TimelineSeries>,
    val ratSpans: Map<Int, List<RatSpan>>,
    val events: List<EventEntity>,
    val paused: List<LongRange>,
    val simVersus: SimVersusResult?,
    val gaps: Map<Int, GapStats>,
    val counts: SessionCounts,
)

/** Compare: sessions in the asked order, one column per target any of them has, ranks per column. */
data class CompareTable(
    val sessions: List<SessionEntity>,
    val columns: List<TargetKey>,
    val cells: Map<Pair<Long, TargetKey>, TargetSummary>,
    val ranks: Map<TargetKey, List<Ranked>>,
) {
    companion object {
        /** [sessions] in the asked order; one column per target any of them has; a missing target has no cell, no rank. */
        fun of(sessions: List<SessionEntity>, targets: Map<Long, List<TargetSummary>>): CompareTable {
            val columns = sessions.flatMap { targets[it.id].orEmpty() }.map { it.key }.distinct()
                .sortedWith(SessionDetailLoader.targetOrder)
            val cells = sessions.flatMap { s -> targets[s.id].orEmpty().map { (s.id to it.key) to it } }.toMap()
            val ranks = columns.associateWith { key ->
                Ranking.rank(sessions.map { s ->
                    val t = cells[s.id to key]
                    RankInput(s.id, t?.tier, t?.primary?.toSummary(), t?.secondary?.median)
                })
            }
            return CompareTable(sessions, columns, cells, ranks)
        }
    }
}

class SessionDetailLoader @Inject constructor(
    private val db: RfWalkerDatabase,
    private val thresholdHolder: ThresholdHolder,
) : SessionDetailSource, CompareSource {
    override val thresholds: Flow<ThresholdSet> get() = thresholdHolder.thresholds

    private val rec get() = db.recorderDao()
    private val sessions get() = db.sessionDao()

    /** Null when the session does not exist (deleted). A session still recording has no targets yet. */
    override fun observe(id: Long): Flow<SessionEntity?> = sessions.observe(id)

    override fun markers(id: Long): Flow<List<MarkerEntity>> = rec.markers(id)

    override suspend fun load(id: Long, set: ThresholdSet): SessionDetail? = withContext(Dispatchers.IO) {
        val session = sessions.get(id) ?: return@withContext null
        val targets = targetsOf(session)
        val events = rec.allEvents(id)
        val paused = Timeline.pausedRanges(events.map { it.type to it.elapsedNs })
        val sampleRows = rec.cellSamples(id).filter { it.simSlot == 0 || it.simSlot == 1 }
        val samples = sampleRows.groupBy { it.simSlot + 1 }.toSortedMap().mapValues { (_, l) -> l.map { it.toCore() } }
        val series = Timeline.series(rec.timelineRows(id), paused)
        val flags = if (targets.isEmpty()) emptyList() else Flags.of(
            readings = rec.statInputs(id).map { FlagSample(it.targetKey, it.metric, it.value) },
            cellSamples = samples,
            wifiMedianDbm = targets.firstOrNull { it.key == TargetKey.WifiConnected }?.primary?.median,
            weakWifiBelowDbm = set[ThresholdKey.WIFI_RSSI].fair,
            startElapsedNs = session.startElapsedNs,
            quality = set.quality(),
        )
        fun points(key: String) = series.firstOrNull { it.targetKey == key }?.segments?.flatten().orEmpty()
        SessionDetail(
            session = session,
            targets = targets,
            flags = flags,
            series = series,
            ratSpans = samples.mapValues { (_, l) -> Timeline.ratSpans(l, paused) },
            events = events,
            paused = paused,
            simVersus = SimVersus.of(points(TargetKey.CellSim(1).text), points(TargetKey.CellSim(2).text)),
            gaps = sampleRows.groupBy { it.simSlot + 1 }.toSortedMap()
                .mapValues { (_, l) -> measurementGaps(l.map { it.measuredElapsedNs }, paused) },
            counts = sessions.rowCounts(id),
        )
    }

    /** Sessions missing from the database are left out; a target a session lacks has no cell and no rank. */
    override suspend fun compareInputs(ids: List<Long>): CompareTable = withContext(Dispatchers.IO) {
        val byId = sessions.getMany(ids).associateBy { it.id }
        val list = ids.distinct().mapNotNull { byId[it] }
        CompareTable.of(list, list.associate { it.id to targetsOf(it) })
    }

    /** Stored stats, or computed in memory when a finished session has none. Recording sessions have none yet. */
    private suspend fun targetsOf(session: SessionEntity): List<TargetSummary> {
        val stored = rec.stats(session.id)
        val stats = when {
            stored.isNotEmpty() -> stored
            session.endWallMs == null -> emptyList()
            else -> rec.buildStatRows(session)
        }
        return stats.groupBy { it.targetKey }
            .mapNotNull { (text, rows) -> TargetKey.parse(text)?.let { summaryOf(it, rows) } }
            .sortedWith(compareBy(targetOrder) { it.key })
    }

    private fun summaryOf(key: TargetKey, rows: List<MetricStatEntity>): TargetSummary {
        val extras = rows.firstOrNull { it.metric == EXTRAS_METRIC }?.extraJson
        val values = rows.filter { it.metric != EXTRAS_METRIC }
        val byMetric = values.associateBy { it.metric }
        var cellular: CellularExtras? = null
        var ssid: SsidExtras? = null
        var tier: RatTier? = null
        var secondary: MetricStatEntity? = null
        val primary: MetricStatEntity? = when (key) {
            is TargetKey.CellSim -> {
                cellular = extras?.let(::cellularExtrasFromJson)
                val share = cellular?.ratSharePct.orEmpty()
                tier = ratTierOfShare(share)
                val rat = mostCommonRat(share) ?: mostCommonRatOfStats(values)
                if (rat != null) {
                    secondary = SurveyMetric.secondaryFor(rat).firstNotNullOfOrNull { m ->
                        byMetric[m.code]?.takeIf { it.median != null }
                    }
                    if (tier == null) tier = RatTier.of(rat)
                }
                rat?.let { byMetric[SurveyMetric.primaryFor(it).code] }
            }
            is TargetKey.WifiConnected -> byMetric[SurveyMetric.WIFI_RSSI.code]
            is TargetKey.WifiSsid -> { ssid = extras?.let(::ssidExtrasFromJson); byMetric[SurveyMetric.WIFI_RSSI.code] }
            is TargetKey.Ble -> byMetric[SurveyMetric.BLE_RSSI.code]
            is TargetKey.Gnss -> byMetric[SurveyMetric.GNSS_TOP4_CN0.code]
        }
        return TargetSummary(key, primary, secondary, values.filter { it !== primary }, cellular, ssid, tier)
    }

    /** Most common in-service RAT in the share map; ties go to the newer RAT. */
    private fun mostCommonRat(share: Map<String, Double>): Rat? =
        share.filterKeys { it != NO_SERVICE_KEY }.mapNotNull { (k, v) -> ratOf(k)?.let { it to v } }
            .maxWithOrNull(compareBy<Pair<Rat, Double>> { it.second }.thenBy { it.first.ordinal })?.first

    /** No extras row (older data): the RAT whose primary metric has the most values. */
    private fun mostCommonRatOfStats(values: List<MetricStatEntity>): Rat? =
        Rat.entries.mapNotNull { rat -> values.firstOrNull { it.metric == SurveyMetric.primaryFor(rat).code }?.let { rat to it.n } }
            .maxByOrNull { it.second }?.first

    companion object {
        /** SIM1, SIM2, connected Wi-Fi, watched SSIDs (A–Z), BLE devices, GNSS. */
        val targetOrder: Comparator<TargetKey> = compareBy<TargetKey>({
            when (it) {
                is TargetKey.CellSim -> it.simNumber - 1
                TargetKey.WifiConnected -> 2
                is TargetKey.WifiSsid -> 3
                is TargetKey.Ble -> 4
                TargetKey.Gnss -> 5
            }
        }, {
            when (it) {
                is TargetKey.WifiSsid -> it.ssid
                is TargetKey.Ble -> it.address
                else -> ""
            }
        })
    }
}

internal fun MetricStatEntity.toSummary(): StatSummary = StatSummary(n, median, mean, min, max, p10, p90, stdev)
