package com.rfwalker.app.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RfWalkerDatabase::class.java)

    @Test fun migrate1To2KeepsSessions() {
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL(
                """INSERT INTO session (id, name, notes, kind, startWallMs, startElapsedNs, endWallMs, endElapsedNs,
                plannedLengthS, lowPower, enabledSources, deviceModel, androidVersion, sim1Operator, sim2Operator,
                settingsSnapshotJson) VALUES (7, 'Kitchen', '', 'LOG', 1000, 5, 2000, 9, NULL, 0, 'CELLULAR',
                'SM-S928B', '17', 'we', 'Vodafone', '{}')"""
            )
            db.execSQL(
                """INSERT INTO reading (sessionId, elapsedNs, measuredElapsedNs, wallMs, source, simSlot, rat, targetKey,
                metric, value, unit) VALUES (7, 6, NULL, 1500, 'CELLULAR', 0, 'LTE', 'CELL:SIM1', 'LTE.RSRP', -90.0, 'dBm')"""
            )
        }
        helper.runMigrationsAndValidate(dbName, 3, true).use { db ->
            db.query("SELECT name, endReason FROM session WHERE id = 7").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Kitchen", c.getString(0))
                assertTrue(c.isNull(1))
            }
            db.query("SELECT COUNT(*) FROM reading WHERE sessionId = 7").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM cell_sample").use { c ->
                c.moveToFirst(); assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test fun migrate2To3KeepsSamplesWithoutMeasurementTime() {
        helper.createDatabase(dbName, 2).use { db ->
            db.execSQL(
                """INSERT INTO session (id, name, notes, kind, startWallMs, startElapsedNs, endWallMs, endElapsedNs,
                plannedLengthS, lowPower, enabledSources, deviceModel, androidVersion, sim1Operator, sim2Operator,
                settingsSnapshotJson, endReason) VALUES (7, 'Kitchen', '', 'LOG', 1000, 5, 2000, 9, NULL, 0, 'CELLULAR',
                'SM-S928B', '17', 'we', 'Vodafone', '{}', 'STOPPED')"""
            )
            db.execSQL(
                """INSERT INTO cell_sample (sessionId, elapsedNs, wallMs, simSlot, rat, pci, channel, cellId)
                VALUES (7, 6, 1500, 0, 'LTE', 33, 1300, 77)"""
            )
        }
        helper.runMigrationsAndValidate(dbName, 3, true).use { db ->
            db.query("SELECT rat, measuredElapsedNs FROM cell_sample WHERE sessionId = 7").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("LTE", c.getString(0))
                assertTrue(c.isNull(1))
            }
        }
    }
}
