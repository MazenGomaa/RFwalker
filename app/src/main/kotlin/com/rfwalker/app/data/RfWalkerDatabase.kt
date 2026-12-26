package com.rfwalker.app.data

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Version 3 (build 18: `session.endReason`, `cell_sample`; build 18b: `cell_sample.measuredElapsedNs`; automatic
 * migrations 1 → 2 → 3, tested). Every later schema change gets a real `Migration` (schemas in `app/schemas/`); never a destructive
 * fallback: data is deleted only by the user. Room turns `PRAGMA foreign_keys` on, so session deletes cascade.
 */
@Database(
    version = 3,
    exportSchema = true,
    entities = [
        SessionEntity::class, MarkerEntity::class, MetricStatEntity::class, ReadingEntity::class,
        CellSnapshotEntity::class, WifiApEntity::class, BleSeenEntity::class, GnssSatEntity::class,
        GnssFixEntity::class, EventEntity::class, CellSampleEntity::class,
    ],
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class RfWalkerDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun readingDao(): ReadingDao
    abstract fun recorderDao(): RecorderDao
    abstract fun exportDao(): ExportDao

    companion object {
        const val FILE_NAME = "rfwalker.db"
    }
}
