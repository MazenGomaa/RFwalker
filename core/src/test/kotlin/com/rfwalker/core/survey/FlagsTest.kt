package com.rfwalker.core.survey

import com.rfwalker.core.cellular.MetricKind
import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlagsTest {
    private val sim1 = "CELL:SIM1"
    private val sim2 = "CELL:SIM2"
    private val s = 1_000_000_000L
    private val start = 50 * s

    private fun rows(key: String, metric: String, vararg v: Double) = v.map { FlagSample(key, metric, it) }
    private fun samples(vararg rats: Rat?) = rats.mapIndexed { i, r -> CellSample(start + i * s, r, 1, 100, 7L) }
    private fun flags(
        readings: List<FlagSample> = emptyList(),
        cells: Map<Int, List<CellSample>> = emptyMap(),
        wifi: Double? = null,
        set: ThresholdSet = ThresholdSet.DEFAULTS,
        wifiCut: Double = -80.0,
    ) = Flags.of(readings, cells, wifi, wifiCut, start, set.quality())

    @Test fun nrPoorUsesNrThresholds() {
        val r = rows(sim1, "NR.SS_RSRP", -95.0, -95.0, -95.0)
        val nrFair = { fair: Double -> ThresholdSet.DEFAULTS.with(ThresholdKey.NR_RSRP, Thresholds(-80.0, -85.0, fair)) }
        assertTrue(flags(r, set = nrFair(-100.0)).isEmpty())
        assertEquals(listOf(SessionFlag.PoorMostOfTime(sim1, 100.0)), flags(r, set = nrFair(-90.0)))
    }

    @Test fun lteUnchangedByNrEdit() {
        val r = rows(sim1, "LTE.RSRP", -95.0, -95.0, -95.0)
        val set = ThresholdSet.DEFAULTS.with(ThresholdKey.NR_RSRP, Thresholds(-80.0, -85.0, -90.0))
        assertTrue(flags(r, set = set).isEmpty())
        assertEquals(ThresholdSet.DEFAULTS[ThresholdKey.LTE_RSRP], set[ThresholdKey.LTE_RSRP])
    }

    @Test fun poorOverHalf() {
        val f = flags(rows(sim1, "LTE.RSRP", -105.0, -105.0, -105.0, -105.0, -105.0, -105.0, -85.0, -85.0, -85.0, -85.0))
        assertEquals(listOf(SessionFlag.PoorMostOfTime(sim1, 60.0)), f)
    }

    @Test fun poorExactlyHalfNoFlag() {
        val f = flags(rows(sim1, "LTE.RSRP", -105.0, -105.0, -105.0, -105.0, -105.0, -85.0, -85.0, -85.0, -85.0, -85.0))
        assertTrue(f.isEmpty())
    }

    @Test fun poorUsesPrimaryOnly() {
        val f = flags(rows(sim1, "LTE.RSRQ", -25.0, -25.0, -25.0) + rows(sim1, "LTE.RSRP", -85.0, -85.0, -85.0))
        assertTrue(f.isEmpty())
    }

    @Test fun poorAcrossRats() {
        val f = flags(rows(sim1, "NR.SS_RSRP", -110.0, -110.0) + rows(sim1, "LTE.RSRP", -110.0, -85.0))
        assertEquals(listOf(SessionFlag.PoorMostOfTime(sim1, 75.0)), f)
    }

    @Test fun noService() {
        val rats = Array<Rat?>(100) { if (it < 4) null else Rat.LTE }
        val f = flags(cells = mapOf(1 to samples(*rats)))
        assertEquals(listOf(SessionFlag.NoService(sim1, 4.0, 4)), f)
    }

    @Test fun fellToLegacy() {
        val f = flags(cells = mapOf(1 to samples(Rat.LTE, Rat.LTE, Rat.UMTS, Rat.LTE, Rat.GSM)))
        assertEquals(listOf(SessionFlag.FellToLegacy(sim1, 2, start + 2 * s, start)), f)
    }

    @Test fun nrToLteIsNotAFall() {
        assertTrue(flags(cells = mapOf(2 to samples(Rat.NR, Rat.LTE, Rat.NR))).isEmpty())
    }

    @Test fun umtsToGsmIsNotAFall() {
        val f = flags(cells = mapOf(1 to samples(Rat.LTE, Rat.UMTS, Rat.GSM)))
        assertEquals(listOf(SessionFlag.FellToLegacy(sim1, 1, start + s, start)), f)
    }

    @Test fun fallAfterNoServiceGapCounts() {
        val f = flags(cells = mapOf(1 to samples(Rat.LTE, null, Rat.UMTS)))
        assertTrue(f.contains(SessionFlag.FellToLegacy(sim1, 1, start + 2 * s, start)))
    }

    @Test fun weakWifi() {
        assertEquals(listOf(SessionFlag.WeakWifi("WIFI:CONNECTED", -81.0, -80.0)), flags(wifi = -81.0))
        assertTrue(flags(wifi = -78.0).isEmpty())
        assertTrue(flags(wifi = null).isEmpty())
    }

    @Test fun weakWifiUsesGivenCut() {
        val f = flags(wifi = -78.0, wifiCut = -75.0)
        assertEquals(listOf("Wi-Fi median −78 dBm (weaker than −75)"), f.map { it.text })
    }

    @Test fun weakWifiDefaultCutIsMinus80() {
        assertTrue(flags(wifi = -78.0, wifiCut = -80.0).isEmpty())
        assertEquals(listOf("Wi-Fi median −81 dBm (weaker than −80)"), flags(wifi = -81.0, wifiCut = -80.0).map { it.text })
    }

    @Test fun weakWifiAtCutIsNotWeak() {
        assertTrue(flags(wifi = -80.0, wifiCut = -80.0).isEmpty())
    }

    @Test fun emptyInputsNoFlags() {
        assertTrue(flags().isEmpty())
        assertTrue(flags(cells = mapOf(1 to emptyList())).isEmpty())
    }

    @Test fun orderSim1ThenSim2ThenWifi() {
        val f = flags(
            readings = rows(sim2, "LTE.RSRP", -110.0, -110.0, -110.0),
            cells = mapOf(2 to samples(null, Rat.LTE), 1 to samples(Rat.LTE, Rat.UMTS)),
            wifi = -81.0,
        )
        assertEquals(listOf(sim1, sim2, sim2, "WIFI:CONNECTED"), f.map { it.targetKey })
    }

    @Test fun exactTexts() {
        assertEquals("SIM1 Poor 62% of the time", SessionFlag.PoorMostOfTime(sim1, 62.0).text)
        assertEquals("SIM2 no service 4% (12 s)", SessionFlag.NoService(sim2, 4.0, 12).text)
        val fell = flags(cells = mapOf(1 to List(186) { CellSample(start + it * s, if (it == 185) Rat.UMTS else Rat.LTE, 1, 1, 1L) } +
            listOf(CellSample(start + 186 * s, Rat.LTE, 1, 1, 1L), CellSample(start + 187 * s, Rat.GSM, 1, 1, 1L))))
        assertEquals(listOf("SIM1 fell to 3G/2G 2× (first at 3:05)"), fell.map { it.text })
        assertEquals("Wi-Fi median −78 dBm (weaker than −75)", SessionFlag.WeakWifi("WIFI:CONNECTED", -78.0, -75.0).text)
    }

    @Test fun metricKind() {
        assertEquals(MetricKind.NR_RSRP, SurveyMetric.NR_SS_RSRP.metricKind())
        assertEquals(MetricKind.RSRP, SurveyMetric.LTE_RSRP.metricKind())
        assertEquals(MetricKind.RSRQ, SurveyMetric.LTE_RSRQ.metricKind())
        assertEquals(MetricKind.NR_SINR, SurveyMetric.NR_SS_SINR.metricKind())
        assertEquals(MetricKind.NR_RSRQ, SurveyMetric.NR_SS_RSRQ.metricKind())
        assertEquals(MetricKind.SINR, SurveyMetric.LTE_SINR.metricKind())
        assertEquals(MetricKind.RSCP, SurveyMetric.UMTS_RSCP.metricKind())
        assertEquals(MetricKind.ECNO, SurveyMetric.UMTS_ECNO.metricKind())
        assertEquals(MetricKind.GSM_RSSI, SurveyMetric.GSM_RSSI.metricKind())
        assertEquals(null, SurveyMetric.WIFI_RSSI.metricKind())
    }
}
