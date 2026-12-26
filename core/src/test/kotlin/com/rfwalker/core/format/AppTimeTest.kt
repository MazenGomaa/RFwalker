package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class AppTimeTest {
    private val zone = ZoneOffset.ofHours(2)
    private val startWallMs = LocalDateTime.of(2026, 11, 5, 8, 0, 0).toInstant(zone).toEpochMilli()

    @Test fun label() {
        assertEquals("T+0 s", AppTime.label(999))
        assertEquals("T+754 s", AppTime.label(754_400))
        assertEquals("T+0 s", AppTime.label(-5)) // clock jitter never shows a negative time
    }

    @Test fun logcatLinesGetTPlusPrefix() {
        val text = "11-05 08:00:00.500  4354  4370 I RFW     : MainActivity created\n" +
            "11-05 08:12:34.000  4354  4370 I RFW     : Exit chosen from the menu"
        val out = AppTime.annotateLogcat(text, startWallMs, zone).lines()
        assertEquals("T+0 s    11-05 08:00:00.500  4354  4370 I RFW     : MainActivity created", out[0])
        assertEquals("T+754 s  11-05 08:12:34.000  4354  4370 I RFW     : Exit chosen from the menu", out[1])
    }

    @Test fun linesWithoutTimeAreKept() {
        val text = "--------- beginning of main\n11-05 08:00:01.000  1  2 I RFW: x"
        val out = AppTime.annotateLogcat(text, startWallMs, zone).lines()
        assertEquals("         --------- beginning of main", out[0])
        assertEquals("T+1 s    11-05 08:00:01.000  1  2 I RFW: x", out[1])
    }

    @Test fun lineBeforeStartIsNotNegative() {
        val out = AppTime.annotateLogcat("11-05 07:59:59.000  1  2 I X: y", startWallMs, zone)
        assertEquals("T+0 s    11-05 07:59:59.000  1  2 I X: y", out)
    }
}
