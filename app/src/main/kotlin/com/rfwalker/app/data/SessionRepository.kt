package com.rfwalker.app.data

import android.os.Build
import com.rfwalker.app.time.TimeSource
import com.rfwalker.app.ui.SessionActions
import com.rfwalker.core.survey.SessionKind
import com.rfwalker.core.survey.Timeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Sessions for the Survey tab. Every write runs on [Dispatchers.IO], so callers may use any dispatcher. */
@Singleton
class SessionRepository @Inject constructor(
    private val db: RfWalkerDatabase,
    private val time: TimeSource,
    private val demoWriter: DemoSessionWriter,
) : SessionActions {
    private val dao get() = db.sessionDao()

    /** Newest first. */
    val sessions: Flow<List<SessionEntity>> = dao.observeAll()

    /** Trimmed; a blank name is ignored (a session always keeps a name). */
    override suspend fun rename(id: Long, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        withContext(Dispatchers.IO) { dao.rename(id, n) }
    }

    override suspend fun setNotes(id: Long, notes: String): Unit = withContext(Dispatchers.IO) { dao.setNotes(id, notes) }

    /** Removes the session and every row of it (one statement, cascading foreign keys). */
    override suspend fun delete(id: Long): Unit = withContext(Dispatchers.IO) { dao.delete(id) }

    override suspend fun setMarkerNote(sessionId: Long, number: Int, note: String?): Unit =
        withContext(Dispatchers.IO) { db.recorderDao().setMarkerNote(sessionId, number, note) }

    /** Paused ranges by session id; sessions without a pause are not in the map. */
    suspend fun pausedRanges(): Map<Long, List<LongRange>> = withContext(Dispatchers.IO) {
        dao.pauseEvents().groupBy { it.sessionId }
            .mapValues { (_, l) -> Timeline.pausedRanges(l.map { it.type to it.elapsedNs }) }
    }

    suspend fun counts(id: Long): SessionCounts = withContext(Dispatchers.IO) { dao.rowCounts(id) }

    /** Demo mode only: the eight "Demo · <spot>" sessions with rows and stats (earlier ones replaced). */
    suspend fun createDemoSessions(): Int = demoWriter.writeAll()

    /** Demo mode only: an ended LOG session with no readings, so the list UI can be tried on the emulator. */
    suspend fun createEmptyForDemo(name: String): Long = withContext(Dispatchers.IO) {
        val wall = time.wallMs()
        val elapsed = time.elapsedNs()
        dao.insert(
            SessionEntity(
                name = name, notes = "", kind = SessionKind.LOG.name,
                startWallMs = wall, startElapsedNs = elapsed, endWallMs = wall, endElapsedNs = elapsed,
                plannedLengthS = null, lowPower = false, enabledSources = "",
                deviceModel = Build.MODEL ?: "", androidVersion = Build.VERSION.RELEASE ?: "",
                sim1Operator = null, sim2Operator = null, settingsSnapshotJson = "{\"demo\":true}",
            )
        )
    }
}
