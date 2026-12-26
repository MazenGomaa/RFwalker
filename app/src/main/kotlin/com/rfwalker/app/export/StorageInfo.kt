package com.rfwalker.app.export

import android.content.Context
import com.rfwalker.app.data.RfWalkerDatabase
import com.rfwalker.app.data.SessionDao
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

data class Storage(val dbBytes: Long, val sessions: Int, val exportCacheBytes: Long)

/** Settings > Storage: database file size (+ WAL/SHM), session count, and the export cache folder. */
class StorageInfo @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: RfWalkerDatabase,
) {
    private val dao: SessionDao get() = db.sessionDao()

    val exportFiles: ExportFiles get() = ExportFiles(File(context.cacheDir, "exports"))

    suspend fun read(): Storage {
        val main = context.getDatabasePath(RfWalkerDatabase.FILE_NAME)
        val dbBytes = listOf(main, File(main.path + "-wal"), File(main.path + "-shm")).sumOf { if (it.isFile) it.length() else 0L }
        return Storage(dbBytes, dao.count(), exportFiles.sizeBytes())
    }
}
