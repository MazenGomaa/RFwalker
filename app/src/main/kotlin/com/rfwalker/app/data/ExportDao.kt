package com.rfwalker.app.data

import androidx.room.Dao
import androidx.room.Query

/** Read-only queries of the export (build 21): counts and keyset pages (`id > :afterId ORDER BY id LIMIT`) per table. */
@Dao
interface ExportDao {
    @Query("SELECT * FROM session WHERE id IN (:ids) ORDER BY startWallMs, id")
    suspend fun sessions(ids: List<Long>): List<SessionEntity>

    @Query("SELECT * FROM marker WHERE sessionId IN (:ids) ORDER BY sessionId, number")
    suspend fun markers(ids: List<Long>): List<MarkerEntity>

    @Query("SELECT * FROM metric_stat WHERE sessionId IN (:ids) ORDER BY sessionId, targetKey, metric")
    suspend fun stats(ids: List<Long>): List<MetricStatEntity>

    @Query("SELECT COUNT(*) FROM reading WHERE sessionId IN (:ids)")
    suspend fun countReading(ids: List<Long>): Long

    @Query("SELECT * FROM reading WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageReading(ids: List<Long>, afterId: Long, limit: Int): List<ReadingEntity>

    @Query("SELECT COUNT(*) FROM cell_sample WHERE sessionId IN (:ids)")
    suspend fun countCellSample(ids: List<Long>): Long

    @Query("SELECT * FROM cell_sample WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageCellSample(ids: List<Long>, afterId: Long, limit: Int): List<CellSampleEntity>

    @Query("SELECT COUNT(*) FROM cell_snapshot WHERE sessionId IN (:ids)")
    suspend fun countCellSnapshot(ids: List<Long>): Long

    @Query("SELECT * FROM cell_snapshot WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageCellSnapshot(ids: List<Long>, afterId: Long, limit: Int): List<CellSnapshotEntity>

    @Query("SELECT COUNT(*) FROM wifi_ap WHERE sessionId IN (:ids)")
    suspend fun countWifiAp(ids: List<Long>): Long

    @Query("SELECT * FROM wifi_ap WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageWifiAp(ids: List<Long>, afterId: Long, limit: Int): List<WifiApEntity>

    @Query("SELECT COUNT(*) FROM ble_seen WHERE sessionId IN (:ids)")
    suspend fun countBleSeen(ids: List<Long>): Long

    @Query("SELECT * FROM ble_seen WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageBleSeen(ids: List<Long>, afterId: Long, limit: Int): List<BleSeenEntity>

    @Query("SELECT COUNT(*) FROM gnss_sat WHERE sessionId IN (:ids)")
    suspend fun countGnssSat(ids: List<Long>): Long

    @Query("SELECT * FROM gnss_sat WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageGnssSat(ids: List<Long>, afterId: Long, limit: Int): List<GnssSatEntity>

    @Query("SELECT COUNT(*) FROM gnss_fix WHERE sessionId IN (:ids)")
    suspend fun countGnssFix(ids: List<Long>): Long

    @Query("SELECT * FROM gnss_fix WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageGnssFix(ids: List<Long>, afterId: Long, limit: Int): List<GnssFixEntity>

    @Query("SELECT COUNT(*) FROM event WHERE sessionId IN (:ids)")
    suspend fun countEvent(ids: List<Long>): Long

    @Query("SELECT * FROM event WHERE sessionId IN (:ids) AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageEvent(ids: List<Long>, afterId: Long, limit: Int): List<EventEntity>
}
