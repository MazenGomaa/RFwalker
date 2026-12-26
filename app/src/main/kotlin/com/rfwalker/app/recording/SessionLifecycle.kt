package com.rfwalker.app.recording

import android.os.Build
import androidx.room.withTransaction
import com.rfwalker.app.data.EventEntity
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.data.MetricStatEntity
import com.rfwalker.app.data.RfWalkerDatabase
import com.rfwalker.app.data.RowTime
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.buildStatRows
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.EventType
import com.rfwalker.core.survey.GapStats
import com.rfwalker.core.survey.SessionKind
import com.rfwalker.core.survey.Timeline
import com.rfwalker.core.survey.measurementGaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What the recording manager needs from storage; [SessionLifecycle] in the app, a fake in JVM tests. */
interface SessionStore {
    suspend fun create(
        name: String, kind: SessionKind, plannedLengthS: Int?, lowPower: Boolean, sources: Set<SourceId>,
        sim1Operator: String?, sim2Operator: String?, settingsSnapshotJson: String,
    ): Long

    suspend fun finish(id: Long, reason: EndReason, endWallMs: Long, endElapsedNs: Long): List<MetricStatEntity>
    suspend fun cancel(id: Long)
    suspend fun addMarker(sessionId: Long, number: Int, elapsedNs: Long, wallMs: Long, note: String?)
    suspend fun setMarkerNote(sessionId: Long, number: Int, note: String?)
    fun markers(sessionId: Long): Flow<List<MarkerEntity>>
    suspend fun sessionNames(): Set<String>
}

/**
 * Creates, ends, cancels and recovers sessions. Statistics are computed from what was stored (the same path for a
 * normal stop and for an interrupted session). Every call runs on [Dispatchers.IO].
 */
@Singleton
class SessionLifecycle @Inject constructor(
    private val db: RfWalkerDatabase,
    private val time: TimeSource,
) : SessionStore {
    private val rec get() = db.recorderDao()
    private val sessions get() = db.sessionDao()

    override suspend fun create(
        name: String, kind: SessionKind, plannedLengthS: Int?, lowPower: Boolean, sources: Set<SourceId>,
        sim1Operator: String?, sim2Operator: String?, settingsSnapshotJson: String,
    ): Long = withContext(Dispatchers.IO) {
        sessions.insert(
            SessionEntity(
                name = name, notes = "", kind = kind.name, startWallMs = time.wallMs(), startElapsedNs = time.elapsedNs(),
                endWallMs = null, endElapsedNs = null, plannedLengthS = plannedLengthS, lowPower = lowPower,
                enabledSources = SourceId.entries.filter { it in sources }.joinToString(",") { it.name },
                deviceModel = Build.MODEL ?: "", androidVersion = Build.VERSION.RELEASE ?: "",
                sim1Operator = sim1Operator, sim2Operator = sim2Operator, settingsSnapshotJson = settingsSnapshotJson,
            )
        )
    }

    /** Stats from the stored rows, stored in one transaction with the end. A second call rebuilds the same rows. */
    override suspend fun finish(id: Long, reason: EndReason, endWallMs: Long, endElapsedNs: Long): List<MetricStatEntity> =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val session = sessions.get(id) ?: return@withTransaction emptyList()
                val rows = rec.buildStatRows(session)
                rec.deleteStats(id)
                rec.insertStats(rows)
                rec.endSession(id, endWallMs, endElapsedNs, reason.name)
                rec.stats(id)
            }
        }

    override suspend fun cancel(id: Long) = withContext(Dispatchers.IO) { sessions.delete(id) }

    override suspend fun addMarker(sessionId: Long, number: Int, elapsedNs: Long, wallMs: Long, note: String?) {
        withContext(Dispatchers.IO) {
            rec.insertMarker(MarkerEntity(sessionId = sessionId, number = number, elapsedNs = elapsedNs, wallMs = wallMs, note = note))
        }
    }

    override suspend fun setMarkerNote(sessionId: Long, number: Int, note: String?) =
        withContext(Dispatchers.IO) { rec.setMarkerNote(sessionId, number, note) }

    override fun markers(sessionId: Long): Flow<List<MarkerEntity>> = rec.markers(sessionId)

    override suspend fun sessionNames(): Set<String> = withContext(Dispatchers.IO) { sessions.names().toSet() }

    /**
     * Spacing of the platform's real cellular measurements per SIM number (distinct sample measurement times; samples
     * are written every second), paused time excluded. Session sheet: "longest gap", "typical".
     */
    suspend fun gapReport(id: Long): Map<Int, GapStats> = withContext(Dispatchers.IO) {
        val paused = pausedRanges(rec.events(id, listOf(EventType.PAUSE, EventType.RESUME)))
        rec.cellSamples(id).groupBy { it.simSlot + 1 }.toSortedMap()
            .mapValues { (_, list) -> measurementGaps(list.map { it.measuredElapsedNs }, paused) }
    }

    /**
     * Closes every unfinished session except [skipId] (the one recording now) as INTERRUPTED. The end is the stored
     * row with the newest wall clock (after a phone restart elapsed time starts again near 0, so the largest elapsed
     * value is not the newest row), or the start when nothing was stored. A session started at or after
     * [startedBeforeWallMs] (the process start) belongs to this process and is never touched. Returns how many were
     * closed.
     */
    suspend fun recoverInterrupted(skipId: Long?, startedBeforeWallMs: Long = Long.MAX_VALUE): Int = withContext(Dispatchers.IO) {
        val open = rec.unfinished().filter { it.id != skipId && it.startWallMs < startedBeforeWallMs }
        for (s in open) {
            val end = rec.lastRowTime(s.id) ?: RowTime(s.startWallMs, s.startElapsedNs)
            rec.insertEvent(EventEntity(sessionId = s.id, elapsedNs = end.elapsedNs, wallMs = end.wallMs, type = EventType.INTERRUPTED, detailJson = "{}"))
            finish(s.id, EndReason.INTERRUPTED, end.wallMs, end.elapsedNs)
        }
        open.size
    }

    private fun pausedRanges(events: List<EventEntity>): List<LongRange> =
        Timeline.pausedRanges(events.map { it.type to it.elapsedNs })
}
