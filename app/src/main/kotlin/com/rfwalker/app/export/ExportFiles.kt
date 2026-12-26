package com.rfwalker.app.export

import java.io.File

/**
 * The export cache folder (`cacheDir/exports/`, shared through the FileProvider). A ZIP is written as
 * `<base>.zip.part` and renamed on success, so a cancelled or failed build never leaves a `.zip` behind.
 */
class ExportFiles(private val dir: File) {
    fun clear() {
        dir.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun partFile(baseName: String): File {
        dir.mkdirs()
        return File(dir, "$baseName.zip.part")
    }

    fun commit(part: File): File {
        val done = File(part.parentFile, part.name.removeSuffix(".part"))
        done.delete()
        check(part.renameTo(done)) { "could not rename ${part.name}" }
        return done
    }

    fun discard(part: File) {
        part.delete()
    }

    fun sizeBytes(): Long = dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
}
