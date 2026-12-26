package com.rfwalker.app.data

import com.rfwalker.core.model.Rat
import com.rfwalker.core.survey.CellSample
import com.rfwalker.core.survey.SessionStatsBuilder
import com.rfwalker.core.survey.SsidBssidRssi
import org.json.JSONObject

/** A stored RAT name back to [Rat]; null for no service or an unknown name. */
internal fun ratOf(name: String?): Rat? = name?.let { n -> Rat.entries.firstOrNull { it.name == n } }

internal fun CellSampleEntity.toCore(): CellSample = CellSample(elapsedNs, ratOf(rat), pci, channel, cellId)

/** The watched SSIDs saved in a session's settings snapshot. */
internal fun watchedSsidsOf(json: String): Set<String> = runCatching {
    val arr = JSONObject(json).optJSONArray("watchedSsids") ?: return emptySet()
    (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }.toSet()
}.getOrDefault(emptySet())

/** Cell samples of a session by SIM number 1/2. */
internal suspend fun RecorderDao.samplesBySim(sessionId: Long): Map<Int, List<CellSample>> =
    cellSamples(sessionId).groupBy { it.simSlot + 1 }.filterKeys { it == 1 || it == 2 }
        .mapValues { (_, list) -> list.map { it.toCore() } }

/**
 * Statistics of a session computed from its stored rows (the same path at stop and when the session screen opens a
 * session that has none stored). Not written here; ids are 0.
 */
suspend fun RecorderDao.buildStatRows(session: SessionEntity): List<MetricStatEntity> {
    val id = session.id
    val watched = watchedSsidsOf(session.settingsSnapshotJson)
    val aps = if (watched.isEmpty()) emptyList() else ssidAps(id, watched.toList()).mapNotNull { ap ->
        ap.ssid?.let { SsidBssidRssi(it, ap.bssid, ap.rssiDbm.toDouble()) }
    }
    return SessionStatsBuilder.build(statInputs(id), samplesBySim(id), aps).map {
        MetricStatEntity(
            sessionId = id, targetKey = it.targetKey, metric = it.metric, unit = it.unit, n = it.summary.n,
            median = it.summary.median, mean = it.summary.mean, min = it.summary.min, max = it.summary.max,
            p10 = it.summary.p10, p90 = it.summary.p90, stdev = it.summary.stdev, extraJson = it.extraJson,
        )
    }
}
