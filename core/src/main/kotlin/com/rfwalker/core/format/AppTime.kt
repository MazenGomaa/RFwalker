package com.rfwalker.core.format

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * "T+N s": whole seconds since the app process started. Shown under the screen title and stamped on the debug
 * log and raw dumps, so a screenshot can be matched with the log.
 */
object AppTime {
    private const val PREFIX_WIDTH = 9
    private val LOGCAT_TIME = Regex("""^(\d{2})-(\d{2}) (\d{2}):(\d{2}):(\d{2})\.(\d{3})""")

    fun label(sinceStartMs: Long): String = "T+${sinceStartMs.coerceAtLeast(0) / 1000} s"

    /**
     * Prefixes each logcat line ("MM-dd HH:mm:ss.SSS ...", threadtime format) with its T+ time relative to
     * [startWallMs]. Logcat has no year: the start's year is used. Lines without a time get blank padding.
     */
    fun annotateLogcat(text: String, startWallMs: Long, zone: ZoneId): String {
        val year = Instant.ofEpochMilli(startWallMs).atZone(zone).year
        return text.lineSequence().joinToString("\n") { line ->
            val m = LOGCAT_TIME.find(line)
            val prefix = m?.let {
                val (mo, d, h, mi, s, ms) = it.destructured
                runCatching {
                    val wall = LocalDateTime.of(year, mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt(), ms.toInt() * 1_000_000)
                        .atZone(zone).toInstant().toEpochMilli()
                    label(wall - startWallMs)
                }.getOrNull()
            } ?: ""
            prefix.padEnd(maxOf(PREFIX_WIDTH, prefix.length + 1)) + line
        }
    }
}
