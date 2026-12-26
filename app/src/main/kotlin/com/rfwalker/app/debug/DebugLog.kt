package com.rfwalker.app.debug

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.rfwalker.core.format.AppTime
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Tag for every app event we log, so the dump is easy to filter. */
const val LOG_TAG = "RFW"

private const val CRASH_FILE = "last_crash.txt"

/** Saves an uncaught exception to disk before the process dies, so the next dump can show it. */
fun installCrashRecorder(context: Context) {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        runCatching {
            File(context.filesDir, CRASH_FILE).writeText(
                "${stamp()} thread=${thread.name}\n${android.util.Log.getStackTraceString(error)}",
            )
        }
        previous?.uncaughtException(thread, error)
    }
}

/** The log files the app keeps: shared copies in `cacheDir/logs/` and the last crash in `filesDir`. */
internal class SavedLogs(private val cacheDir: File, private val filesDir: File) {
    private fun all(): List<File> =
        (File(cacheDir, "logs").listFiles()?.filter { it.isFile } ?: emptyList()) + File(filesDir, CRASH_FILE)

    fun bytes(): Long = all().filter { it.exists() }.sumOf { it.length() }
    fun delete() { all().forEach { it.delete() } }
}

private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())

/** Milliseconds since this app process started (public `Process.getStartElapsedRealtime`). */
fun sinceAppStartMs(): Long = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()

/** "T+N s" for now; the counter under the screen title shows the same value. */
fun appTimeLabel(): String = AppTime.label(sinceAppStartMs())

/** Wall-clock time the process started, derived from the elapsed-realtime clock. */
fun appStartWallMs(): Long = System.currentTimeMillis() - sinceAppStartMs()

/**
 * Builds the debug log: a device header, the previous crash if any, and this app's own logcat
 * (Android only lets an app read its own process's log, which is exactly what we want here).
 */
@Singleton
class DebugLogExporter @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun collect(): String = withContext(Dispatchers.IO) {
        buildString {
            appendLine("RF Walker debug log")
            appendLine("Created: ${stamp()}  (${appTimeLabel()})")
            appendLine("App started: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(appStartWallMs()))}  (T+0 s)")
            appendLine("Each logcat line starts with T+ seconds since the app started, as shown under the screen title.")
            appendLine("App: ${versionName()}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine()
            val crash = File(context.filesDir, CRASH_FILE)
            if (crash.exists()) {
                appendLine("===== Previous crash =====")
                appendLine(crash.readText())
                appendLine()
            }
            appendLine("===== logcat (this app's process only) =====")
            appendLine(readLogcat())
        }
    }

    /** Writes [text] to a file under the cache folder and returns it, ready to share. */
    suspend fun writeFile(text: String): File = writeNamed("rfwalker-log", text)

    /** Same, with a custom name prefix; only older files with the same prefix are removed. */
    suspend fun writeNamed(prefix: String, text: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "logs").apply { mkdirs() }
        dir.listFiles()?.filter { it.name.startsWith("$prefix-") }?.forEach { it.delete() } // keep only the latest
        File(dir, "$prefix-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.txt")
            .apply { writeText(text) }
    }

    private val saved get() = SavedLogs(context.cacheDir, context.filesDir)

    /** Size of the kept log files (Settings > Diagnostics). Blocking file access: call off the main thread. */
    fun savedBytes(): Long = saved.bytes()
    fun deleteSaved() = saved.delete()

    private fun versionName(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    private fun readLogcat(): String = runCatching {
        val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${Process.myPid()}")
            .redirectErrorStream(true)
            .start()
        val out = process.inputStream.bufferedReader().readText()
        process.destroy()
        if (out.isBlank()) "(logcat returned nothing)"
        else AppTime.annotateLogcat(out, appStartWallMs(), ZoneId.systemDefault())
    }.getOrElse { "(could not read logcat: ${it.message})" }
}
