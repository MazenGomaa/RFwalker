package com.rfwalker.core.survey

import java.time.LocalTime
import java.util.Locale

/** Why a session ended; stored by name in `session.endReason` (null while recording and for build-17 rows). */
enum class EndReason { STOPPED, TIMED_DONE, INTERRUPTED }

/**
 * `metric_stat.metric` of a row that holds only `extraJson` (cellular or SSID extras): all numbers null, `n` = the
 * number of samples the extras were computed from.
 */
const val EXTRAS_METRIC = "EXTRAS"

/** "Timed 14:05" / "Log 14:05", 24-hour local time (design: default session names). */
fun defaultSessionName(kind: SessionKind, localTime: LocalTime): String {
    val word = when (kind) {
        SessionKind.TIMED -> "Timed"
        SessionKind.LOG -> "Log"
    }
    return String.format(Locale.ROOT, "%s %02d:%02d", word, localTime.hour, localTime.minute)
}

private val NUMBERED = Regex("""^(.*) (\d+)$""")

/**
 * Name of the next TIMED session made with **Again**: "Kitchen" → "Kitchen 2", "Kitchen 2" → "Kitchen 3"; a name
 * already in [existing] is skipped. Only a number after a space counts ("Room101" → "Room101 2").
 */
fun againName(name: String, existing: Set<String>): String {
    val m = NUMBERED.matchEntire(name)
    val base = m?.groupValues?.get(1) ?: name
    var n = (m?.groupValues?.get(2)?.toIntOrNull() ?: 1) + 1
    while ("$base $n" in existing) n++
    return "$base $n"
}
