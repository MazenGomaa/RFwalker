package com.rfwalker.core.format

/**
 * What the Debug log screen shows. The shared file always has the complete log; the screen shows only the newest
 * [maxLines] lines so a big log does not make the UI jank. "App only" keeps the header and this app's own lines
 * (tag `RFW`), which is what is needed to follow sources, scans and events.
 */
object LogView {
    private val appTag = Regex("""\sRFW\s*:""")

    data class View(val lines: List<String>, val hiddenOlder: Int, val totalLines: Int)

    fun build(fullText: String, appOnly: Boolean, maxLines: Int = 400): View {
        val all = fullText.lines()
        // Header = everything before the first logcat section marker.
        val headerEnd = all.indexOfFirst { it.startsWith("=====") }.let { if (it < 0) 0 else it + 1 }
        val header = all.take(headerEnd)
        val body = all.drop(headerEnd).let { b -> if (appOnly) b.filter { appTag.containsMatchIn(it) } else b }
        val shown = body.takeLast(maxLines)
        return View(header + shown, body.size - shown.size, all.size)
    }
}
