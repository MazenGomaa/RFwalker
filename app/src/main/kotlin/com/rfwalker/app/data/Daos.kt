package com.rfwalker.app.data

import androidx.room.Dao
import androidx.room.Transaction
import com.rfwalker.core.survey.StatInput
import com.rfwalker.core.survey.TimelineRow
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Row counts of one session per table (shown in the session sheet; 0 after a delete). */
data class SessionCounts(
    val readings: Int,
    val cellSnapshots: Int,
    val wifiAps: Int,
    val bleSeen: Int,
    val gnssSats: Int,
    val events: Int,
    val markers: Int,
    val cellSamples: Int = 0,
)

/** One `pause` or `resume` event. */
data class PauseEvent(val sessionId: Long, val type: String, val elapsedNs: Long)

@Dao
interface SessionDao {
    @Insert suspend fun insert(session: SessionEntity): Long

    @Query("SELECT * FROM session ORDER BY startWallMs DESC, id DESC")
    fun observeAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun get(id: Long): SessionEntity?

    /** Emits null once the session is deleted. */
    @Query("SELECT * FROM session WHERE id = :id")
    fun observe(id: Long): Flow<SessionEntity?>

    @Query("SELECT COUNT(*) FROM session")
    suspend fun count(): Int

    @Query("SELECT * FROM session WHERE id IN (:ids)")
    suspend fun getMany(ids: List<Long>): List<SessionEntity>

    @Query("SELECT sessionId, type, elapsedNs FROM event WHERE type IN ('pause', 'resume')")
    suspend fun pauseEvents(): List<PauseEvent>

    @Query("SELECT name FROM session")
    suspend fun names(): List<String>

    @Query("UPDATE session SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE session SET notes = :notes WHERE id = :id")
    suspend fun setNotes(id: Long, notes: String)

    /** Child rows go with it (foreign keys, CASCADE), in the same statement's transaction. */
    @Query("DELETE FROM session WHERE id = :id")
    suspend fun delete(id: Long)

    /** Demo mode: removes earlier demo sessions (name prefix and the demo settings snapshot both match). */
    @Query("DELETE FROM session WHERE name LIKE :namePrefix || '%' AND settingsSnapshotJson = :snapshot")
    suspend fun deleteDemo(namePrefix: String, snapshot: String)

    @Query(
        """SELECT
        (SELECT COUNT(*) FROM reading WHERE sessionId = :id) AS readings,
        (SELECT COUNT(*) FROM cell_snapshot WHERE sessionId = :id) AS cellSnapshots,
        (SELECT COUNT(*) FROM wifi_ap WHERE sessionId = :id) AS wifiAps,
        (SELECT COUNT(*) FROM ble_seen WHERE sessionId = :id) AS bleSeen,
        (SELECT COUNT(*) FROM gnss_sat WHERE sessionId = :id) AS gnssSats,
        (SELECT COUNT(*) FROM event WHERE sessionId = :id) AS events,
        (SELECT COUNT(*) FROM marker WHERE sessionId = :id) AS markers,
        (SELECT COUNT(*) FROM cell_sample WHERE sessionId = :id) AS cellSamples"""
    )
    suspend fun rowCounts(id: Long): SessionCounts
}

/** Writes of the recorder (build 18) and reads of the session screen (build 19). */
@Dao
interface ReadingDao {
    @Insert suspend fun insertMarkers(rows: List<MarkerEntity>)
    @Insert suspend fun insertStats(rows: List<MetricStatEntity>)
    @Insert suspend fun insertReadings(rows: List<ReadingEntity>)
    @Insert suspend fun insertCellSnapshots(rows: List<CellSnapshotEntity>)
    @Insert suspend fun insertWifiAps(rows: List<WifiApEntity>)
    @Insert suspend fun insertBleSeen(rows: List<BleSeenEntity>)
    @Insert suspend fun insertGnssSats(rows: List<GnssSatEntity>)
    @Insert suspend fun insertGnssFixes(rows: List<GnssFixEntity>)
    @Insert suspend fun insertEvents(rows: List<EventEntity>)

    @Query("SELECT * FROM reading WHERE sessionId = :sessionId ORDER BY elapsedNs, id")
    suspend fun readings(sessionId: Long): List<ReadingEntity>

    @Query("SELECT COUNT(*) FROM metric_stat WHERE sessionId = :sessionId")
    suspend fun countStats(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM gnss_fix WHERE sessionId = :sessionId")
    suspend fun countGnssFixes(sessionId: Long): Int
}

/** Every row of one recorder second, written in one transaction. */
data class SecondRows(
    val readings: List<ReadingEntity> = emptyList(),
    val cellSnapshots: List<CellSnapshotEntity> = emptyList(),
    val cellSamples: List<CellSampleEntity> = emptyList(),
    val wifiAps: List<WifiApEntity> = emptyList(),
    val bleSeen: List<BleSeenEntity> = emptyList(),
    val gnssSats: List<GnssSatEntity> = emptyList(),
    val gnssFixes: List<GnssFixEntity> = emptyList(),
    val events: List<EventEntity> = emptyList(),
) {
    val size: Int
        get() = readings.size + cellSnapshots.size + cellSamples.size + wifiAps.size + bleSeen.size + gnssSats.size +
            gnssFixes.size + events.size

    fun isEmpty(): Boolean = size == 0

    operator fun plus(o: SecondRows) = SecondRows(
        readings + o.readings, cellSnapshots + o.cellSnapshots, cellSamples + o.cellSamples, wifiAps + o.wifiAps,
        bleSeen + o.bleSeen, gnssSats + o.gnssSats, gnssFixes + o.gnssFixes, events + o.events,
    )
}

/** Newest stored row of a session by wall clock, with its elapsed time (recovery after a crash or restart). */
data class RowTime(val wallMs: Long, val elapsedNs: Long)

/** Writes and reads of the recorder and the session lifecycle (build 18). */
@Dao
abstract class RecorderDao {
    @Insert protected abstract suspend fun insertReadings(rows: List<ReadingEntity>)
    @Insert protected abstract suspend fun insertCellSnapshots(rows: List<CellSnapshotEntity>)
    @Insert protected abstract suspend fun insertCellSamples(rows: List<CellSampleEntity>)
    @Insert protected abstract suspend fun insertWifiAps(rows: List<WifiApEntity>)
    @Insert protected abstract suspend fun insertBleSeen(rows: List<BleSeenEntity>)
    @Insert protected abstract suspend fun insertGnssSats(rows: List<GnssSatEntity>)
    @Insert protected abstract suspend fun insertGnssFixes(rows: List<GnssFixEntity>)
    @Insert protected abstract suspend fun insertEvents(rows: List<EventEntity>)

    /** All rows of one second, or none of them. */
    @Transaction
    open suspend fun writeSecond(rows: SecondRows) {
        if (rows.readings.isNotEmpty()) insertReadings(rows.readings)
        if (rows.cellSnapshots.isNotEmpty()) insertCellSnapshots(rows.cellSnapshots)
        if (rows.cellSamples.isNotEmpty()) insertCellSamples(rows.cellSamples)
        if (rows.wifiAps.isNotEmpty()) insertWifiAps(rows.wifiAps)
        if (rows.bleSeen.isNotEmpty()) insertBleSeen(rows.bleSeen)
        if (rows.gnssSats.isNotEmpty()) insertGnssSats(rows.gnssSats)
        if (rows.gnssFixes.isNotEmpty()) insertGnssFixes(rows.gnssFixes)
        if (rows.events.isNotEmpty()) insertEvents(rows.events)
    }

    @Insert abstract suspend fun insertMarker(marker: MarkerEntity): Long

    @Query("UPDATE marker SET note = :note WHERE sessionId = :sessionId AND number = :number")
    abstract suspend fun setMarkerNote(sessionId: Long, number: Int, note: String?)

    @Query("SELECT * FROM marker WHERE sessionId = :sessionId ORDER BY number")
    abstract fun markers(sessionId: Long): Flow<List<MarkerEntity>>

    @Query("UPDATE session SET endWallMs = :endWallMs, endElapsedNs = :endElapsedNs, endReason = :endReason WHERE id = :id")
    abstract suspend fun endSession(id: Long, endWallMs: Long, endElapsedNs: Long, endReason: String)

    @Query("SELECT * FROM session WHERE endWallMs IS NULL ORDER BY id")
    abstract suspend fun unfinished(): List<SessionEntity>

    @Query(
        """SELECT wallMs, elapsedNs FROM (
            SELECT wallMs, elapsedNs FROM reading WHERE sessionId = :sessionId
            UNION ALL SELECT wallMs, elapsedNs FROM cell_snapshot WHERE sessionId = :sessionId
            UNION ALL SELECT wallMs, elapsedNs FROM cell_sample WHERE sessionId = :sessionId
            UNION ALL SELECT wallMs, elapsedNs FROM wifi_ap WHERE sessionId = :sessionId
            UNION ALL SELECT wallMs, elapsedNs FROM ble_seen WHERE sessionId = :sessionId
            UNION ALL SELECT wallMs, elapsedNs FROM gnss_sat WHERE sessionId = :sessionId
            UNION ALL SELECT wallMs, elapsedNs FROM event WHERE sessionId = :sessionId
        ) ORDER BY wallMs DESC LIMIT 1"""
    )
    abstract suspend fun lastRowTime(sessionId: Long): RowTime?

    @Query("SELECT targetKey, metric, unit, value FROM reading WHERE sessionId = :sessionId ORDER BY elapsedNs, id")
    abstract suspend fun statInputs(sessionId: Long): List<StatInput>

    @Query("SELECT * FROM cell_sample WHERE sessionId = :sessionId ORDER BY elapsedNs, id")
    abstract suspend fun cellSamples(sessionId: Long): List<CellSampleEntity>

    @Query("SELECT * FROM wifi_ap WHERE sessionId = :sessionId AND ssid IN (:ssids) ORDER BY elapsedNs, id")
    abstract suspend fun ssidAps(sessionId: Long, ssids: List<String>): List<WifiApEntity>

    @Query("SELECT * FROM event WHERE sessionId = :sessionId AND type IN (:types) ORDER BY elapsedNs, id")
    abstract suspend fun events(sessionId: Long, types: List<String>): List<EventEntity>

    @Insert abstract suspend fun insertEvent(event: EventEntity)

    @Query("DELETE FROM metric_stat WHERE sessionId = :sessionId")
    abstract suspend fun deleteStats(sessionId: Long)

    @Insert abstract suspend fun insertStats(rows: List<MetricStatEntity>)

    @Query("SELECT * FROM metric_stat WHERE sessionId = :sessionId ORDER BY targetKey, metric")
    abstract suspend fun stats(sessionId: Long): List<MetricStatEntity>

    /** Rows the timeline plots (SIMs and the connected Wi-Fi), oldest first. */
    @Query(
        """SELECT targetKey, metric, elapsedNs, measuredElapsedNs, value FROM reading
        WHERE sessionId = :sessionId AND (targetKey IN ('CELL:SIM1', 'CELL:SIM2', 'WIFI:CONNECTED') OR targetKey LIKE 'BLE:%')
        ORDER BY elapsedNs, id"""
    )
    abstract suspend fun timelineRows(sessionId: Long): List<TimelineRow>

    @Query("SELECT * FROM event WHERE sessionId = :sessionId ORDER BY elapsedNs, id")
    abstract suspend fun allEvents(sessionId: Long): List<EventEntity>
}
