package com.rfwalker.app.export

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportFilesTest {
    private val dir: File = Files.createTempDirectory("exports").toFile()
    private val files = ExportFiles(dir)

    @Test fun commitRenamesPart() {
        val part = files.partFile("rfwalker_x")
        part.writeText("zip")
        assertEquals("rfwalker_x.zip.part", part.name)
        val done = files.commit(part)
        assertEquals("rfwalker_x.zip", done.name)
        assertTrue(done.exists())
        assertFalse(part.exists())
        assertEquals("zip", done.readText())
    }

    @Test fun discardRemovesPart() {
        val part = files.partFile("rfwalker_y")
        part.writeText("half")
        files.discard(part)
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test fun clearEmptiesFolder() {
        File(dir, "a.zip").writeText("1")
        File(dir, "b.zip.part").writeText("2")
        files.clear()
        assertEquals(0, dir.listFiles()!!.size)
        assertTrue(dir.isDirectory)
    }

    @Test fun sizeBytesSumsFiles() {
        File(dir, "a.zip").writeText("123")
        File(dir, "b.zip").writeText("4567")
        assertEquals(7L, files.sizeBytes())
        assertEquals(0L, ExportFiles(File(dir, "missing")).sizeBytes())
    }
}
