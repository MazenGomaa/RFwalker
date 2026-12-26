package com.rfwalker.app.data

import android.os.Build
import androidx.room.withTransaction
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.DemoSessions
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.SessionKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Demo mode only: writes the eight [DemoSessions] spots as finished TIMED sessions named "Demo · <spot>", with rows,
 * markers and stats, replacing the ones written before. Only rows with the demo snapshot are ever replaced.
 */
class DemoSessionWriter @Inject constructor(
    private val db: RfWalkerDatabase,
    private val time: TimeSource,
) {
    suspend fun writeAll(): Int = withContext(Dispatchers.IO) {
        val rec = db.recorderDao()
        val sessions = db.sessionDao()
        val nowWall = time.wallMs()
        val nowElapsed = time.elapsedNs()
        db.withTransaction {
            sessions.deleteDemo(NAME_PREFIX, DEMO_SNAPSHOT)
            DemoSessions.SPOTS.forEachIndexed { i, spot ->
                val gapMs = (DemoSessions.SPOTS.size - i) * 10 * 60_000L
                val startWall = nowWall - gapMs
                val start = nowElapsed
                val endNs = start + spot.lengthS * NS
                val base = SessionEntity(
                    name = NAME_PREFIX + spot.name, notes = "", kind = SessionKind.TIMED.name,
                    startWallMs = startWall, startElapsedNs = start,
                    endWallMs = startWall + spot.lengthS * 1000L, endElapsedNs = endNs, plannedLengthS = spot.lengthS,
                    lowPower = false, enabledSources = listOf(SourceId.CELLULAR, SourceId.WIFI).joinToString(",") { it.name },
                    deviceModel = Build.MODEL ?: "", androidVersion = Build.VERSION.RELEASE ?: "",
                    sim1Operator = "Demo 1", sim2Operator = spot.sim2?.let { "Demo 2" }, settingsSnapshotJson = DEMO_SNAPSHOT,
                    endReason = EndReason.TIMED_DONE.name,
                )
                val id = sessions.insert(base)
                val rows = DemoSessions.rows(spot, seed = i.toLong() + 1)
                fun wallOf(offsetNs: Long) = startWall + offsetNs / 1_000_000L
                rec.writeSecond(
                    SecondRows(
                        readings = rows.readings.map { r ->
                            ReadingEntity(
                                sessionId = id, elapsedNs = start + r.offsetNs, measuredElapsedNs = start + r.offsetNs,
                                wallMs = wallOf(r.offsetNs),
                                source = if (r.targetKey.startsWith("WIFI")) SourceId.WIFI.name else SourceId.CELLULAR.name,
                                simSlot = r.targetKey.removePrefix("CELL:SIM").toIntOrNull()?.minus(1), rat = r.rat?.name,
                                targetKey = r.targetKey, metric = r.metric, value = r.value, unit = r.unit,
                            )
                        },
                        cellSamples = rows.cellSamples.flatMap { (sim, list) ->
                            list.map { c ->
                                CellSampleEntity(
                                    sessionId = id, elapsedNs = start + c.elapsedNs, wallMs = wallOf(c.elapsedNs),
                                    simSlot = sim - 1, rat = c.rat?.name, pci = c.pci, channel = c.channel, cellId = c.cellId,
                                    measuredElapsedNs = if (c.rat == null) null else start + c.elapsedNs,
                                )
                            }
                        },
                        events = rows.events.map { (offsetNs, type) ->
                            EventEntity(sessionId = id, elapsedNs = start + offsetNs, wallMs = wallOf(offsetNs), type = type, detailJson = "{\"demo\":true}")
                        },
                    )
                )
                spot.markers.forEachIndexed { k, (sec, note) ->
                    rec.insertMarker(MarkerEntity(sessionId = id, number = k + 1, elapsedNs = start + sec * NS, wallMs = startWall + sec * 1000L, note = note))
                }
                rec.insertStats(rec.buildStatRows(base.copy(id = id)))
            }
        }
        DemoSessions.SPOTS.size
    }

    companion object {
        const val NAME_PREFIX = "Demo · "
        const val DEMO_SNAPSHOT = "{\"demo\":true}"
        private const val NS = 1_000_000_000L
    }
}
