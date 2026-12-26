package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogViewTest {
    private val text = buildString {
        appendLine("RF Walker debug log")
        appendLine("Device: test")
        appendLine("===== logcat (this app's process only) =====")
        for (i in 1..10) {
            appendLine("11-05 04:51:3$i.000 1 1 I RFW     : event $i")
            appendLine("11-05 04:51:3$i.000 1 1 D vulkan  : noise $i")
        }
    }.trimEnd()

    @Test fun appOnlyKeepsHeaderAndAppLines() {
        val v = LogView.build(text, appOnly = true)
        assertEquals("RF Walker debug log", v.lines.first())
        assertTrue(v.lines.none { "vulkan" in it })
        assertEquals(10, v.lines.count { "RFW" in it })
        assertEquals(0, v.hiddenOlder)
    }

    @Test fun onlyTheNewestLinesAreShown() {
        val v = LogView.build(text, appOnly = false, maxLines = 4)
        assertEquals(3 + 4, v.lines.size)
        assertEquals(16, v.hiddenOlder)
        assertTrue(v.lines.last().contains("noise 10"))
    }

    @Test fun textWithoutSectionMarkerIsAllBody() {
        val v = LogView.build("a\nb\nc", appOnly = false, maxLines = 2)
        assertEquals(listOf("b", "c"), v.lines)
        assertEquals(1, v.hiddenOlder)
    }
}
