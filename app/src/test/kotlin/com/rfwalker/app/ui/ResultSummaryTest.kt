package com.rfwalker.app.ui

import com.rfwalker.app.data.MetricStatEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultSummaryTest {
    private fun stat(target: String, metric: String, n: Int, median: Double?, p10: Double? = median, extra: String? = null) =
        MetricStatEntity(sessionId = 1, targetKey = target, metric = metric, unit = if (metric == "EXTRAS") "" else "dBm",
            n = n, median = median, mean = median, min = median, max = median, p10 = p10, p90 = median, stdev = null, extraJson = extra)

    @Test fun primaryIsTheMostSampledPrimaryMetric() {
        val rows = ResultSummary.lines(listOf(
            stat("CELL:SIM1", "NR.SS_RSRP", 4, -100.0, -104.0),
            stat("CELL:SIM1", "LTE.RSRP", 20, -90.0, -95.0),
            stat("CELL:SIM1", "LTE.RSRQ", 20, -10.0),
            stat("WIFI:CONNECTED", "WIFI.RSSI", 30, -55.0, -60.0),
        ))
        assertEquals(listOf("SIM1", "Wi-Fi"), rows.map { it.label })
        assertEquals("LTE −90 dBm · p10 −95 · n 20", rows[0].value)
        assertEquals("−55 dBm · p10 −60 · n 30", rows[1].value)
    }

    @Test fun fewValuesSayInsufficient() {
        val rows = ResultSummary.lines(listOf(stat("CELL:SIM2", "LTE.RSRP", 2, -90.0)))
        assertEquals("insufficient data (n 2)", rows.single().value)
    }

    @Test fun cellExtrasLine() {
        val extra = """{"samples":10,"ratSharePct":{"LTE":90.0,"NONE":10.0},"noServicePct":10.0,"distinctCells":2,"mostSeenPci":5,"mostSeenChannel":1300,"handovers":3}"""
        val e = ResultSummary.cellExtras(listOf(stat("CELL:SIM1", "EXTRAS", 10, null, extra = extra)))
        assertEquals(listOf("SIM1" to "3 handovers · no service 10 %"), e)
        assertNull(ResultSummary.number(extra, "missing"))
    }

    @Test fun gnssUsesTop4AndCountIsPlain() {
        val rows = ResultSummary.lines(listOf(
            MetricStatEntity(sessionId = 1, targetKey = "GNSS", metric = "GNSS.TOP4_CN0", unit = "dB-Hz", n = 5, median = 33.4,
                mean = null, min = null, max = null, p10 = 30.0, p90 = null, stdev = null, extraJson = null),
        ))
        assertEquals("33 dB-Hz · p10 30 · n 5", rows.single().value)
    }
}
