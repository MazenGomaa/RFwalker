package com.rfwalker.app.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SavedLogFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun nothingSavedIsZero() {
        val cache = tmp.newFolder("cache"); val files = tmp.newFolder("files")
        assertEquals(0L, SavedLogs(cache, files).bytes())
    }

    @Test
    fun countsLogFilesAndCrashFileOnly() {
        val cache = tmp.newFolder("cache"); val files = tmp.newFolder("files")
        File(cache, "logs").apply { mkdirs() }.resolve("rfwalker-log-1.txt").writeText("12345")
        File(cache, "logs").resolve("rfwalker-raw-2.txt").writeText("123")
        File(cache, "exports").apply { mkdirs() }.resolve("x.zip").writeText("not a log")
        File(files, "last_crash.txt").writeText("12")
        assertEquals(10L, SavedLogs(cache, files).bytes())
    }

    @Test
    fun deleteRemovesOnlyLogs() {
        val cache = tmp.newFolder("cache"); val files = tmp.newFolder("files")
        File(cache, "logs").apply { mkdirs() }.resolve("rfwalker-log-1.txt").writeText("12345")
        val export = File(cache, "exports").apply { mkdirs() }.resolve("x.zip").apply { writeText("keep") }
        File(files, "last_crash.txt").writeText("12")
        SavedLogs(cache, files).delete()
        assertEquals(0L, SavedLogs(cache, files).bytes())
        assertFalse(File(files, "last_crash.txt").exists())
        assertTrue(export.exists())
    }
}
