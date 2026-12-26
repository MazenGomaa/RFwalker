package com.rfwalker.core.survey

/** Names for the empty demo sessions: "Demo session N", N one above the highest number in use. */
object DemoNames {
    private val NAME = Regex("Demo session (\\d{1,9})")

    fun next(existing: List<String>): String {
        val highest = existing.mapNotNull { NAME.matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0
        return "Demo session ${highest + 1}"
    }
}
