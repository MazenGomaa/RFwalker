package com.rfwalker.core.capability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapabilityReportTest {
    @Test fun roundTripKeepsEveryValueType() {
        val r = CapabilityReport(
            schema = CapabilityReport.SCHEMA, wallMs = 1_764_700_000_123L, appVersion = "0.22 (22)", sdkInt = 36,
            model = "samsung SM-S928B \"quoted\"",
            answers = mapOf(
                "a.bool" to ProbeValue.Bool(true),
                "b.num" to ProbeValue.Num(12_345_678_901L),
                "c.text" to ProbeValue.Text("Qualcomm GNSS GEN9 2023"),
                "d.nc" to ProbeValue.NotCheckable("Bluetooth was off"),
                "e.threw" to ProbeValue.Threw("SecurityException: x"),
            ),
        )
        assertEquals(r, CapabilityReport.parse(r.toJson()))
    }

    @Test fun parseRejectsGarbageAndOtherSchema() {
        assertNull(CapabilityReport.parse("x"))
        assertNull(CapabilityReport.parse("""{"schema":2,"wallMs":1,"appVersion":"a","sdkInt":30,"model":"m","answers":{}}"""))
        assertNull(CapabilityReport.parse("""{"schema":1}"""))
    }
}
