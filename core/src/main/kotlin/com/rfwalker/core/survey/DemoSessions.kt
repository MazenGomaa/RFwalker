package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat
import kotlin.random.Random

/**
 * One SIM of a demo spot. [primaryDbm] is the centre of the primary metric of [rat] (null = no service throughout);
 * values vary by up to ±[spreadDb]. [noServiceSeconds] are seconds with no service; from [fallToUmtsAtS] the SIM is on
 * 3G for [FALL_LENGTH_S] seconds.
 */
data class DemoSim(val rat: Rat?, val primaryDbm: Double, val spreadDb: Double, val noServiceSeconds: IntRange?, val fallToUmtsAtS: Int?)

/** A demo session: one place. [markers] are (second, note). */
data class DemoSpot(
    val name: String,
    val lengthS: Int,
    val sim1: DemoSim,
    val sim2: DemoSim?,
    val wifiDbm: Double?,
    val markers: List<Pair<Int, String>>,
)

/** One reading row; [offsetNs] from the session start. */
data class DemoReading(val offsetNs: Long, val targetKey: String, val metric: String, val unit: String, val rat: Rat?, val value: Double)

/**
 * Cell samples by SIM number (elapsedNs = offset from 0; the writer adds the session start), readings, and events
 * (offset, [EventType]) derived from the samples: a RAT change is a mode change, losing or regaining service.
 */
data class DemoRows(
    val cellSamples: Map<Int, List<CellSample>>,
    val readings: List<DemoReading>,
    val events: List<Pair<Long, String>> = emptyList(),
)

/**
 * Demo mode only: eight made-up sessions that exercise Compare, ranking and the flags (no service, a fall to 3G, a
 * tie, a session too short to rank, a missing SIM2). Not measurements; they are written only in demo mode.
 */
object DemoSessions {
    private const val S = 1_000_000_000L
    const val FALL_LENGTH_S = 10

    private fun sim(rat: Rat?, dbm: Double, noService: IntRange? = null, fallAt: Int? = null) =
        DemoSim(rat, dbm, 3.0, noService, fallAt)

    val SPOTS: List<DemoSpot> = listOf(
        DemoSpot("Kitchen window", 60, sim(Rat.LTE, -88.0), sim(Rat.NR, -92.0), -55.0, listOf(10 to "kettle on", 25 to "door closed")),
        DemoSpot("Bedroom", 60, sim(Rat.LTE, -101.0), sim(Rat.LTE, -97.0), -68.0, emptyList()),
        DemoSpot("Hallway", 60, sim(Rat.LTE, -95.0, fallAt = 40), sim(Rat.UMTS, -80.0), -72.0, listOf(40 to "stairs")),
        DemoSpot("Basement", 60, sim(Rat.LTE, -112.0, noService = 20..45), sim(Rat.GSM, -90.0), -80.0, emptyList()),
        DemoSpot("Balcony", 60, sim(Rat.NR, -82.0), sim(Rat.LTE, -85.0), -62.0, emptyList()),
        DemoSpot("Office desk", 60, sim(Rat.LTE, -93.0).copy(spreadDb = 0.2), sim(Rat.LTE, -93.5).copy(spreadDb = 0.2), -50.0, emptyList()),
        DemoSpot("Car", 90, sim(Rat.LTE, -99.0), null, null, emptyList()),
        DemoSpot("Short test", 2, sim(Rat.LTE, -90.0), sim(Rat.LTE, -91.0), -60.0, emptyList()),
    )

    /** Deterministic for a [seed]: one cell sample per SIM per second, its primary and secondary readings, Wi-Fi RSSI. */
    fun rows(spot: DemoSpot, seed: Long): DemoRows {
        val rnd = Random(seed)
        val samples = mutableMapOf<Int, MutableList<CellSample>>()
        val readings = mutableListOf<DemoReading>()
        val sims = listOfNotNull(1 to spot.sim1, spot.sim2?.let { 2 to it })
        for (sec in 0 until spot.lengthS) {
            val t = sec * S
            for ((n, sim) in sims) {
                val rat = ratAt(sim, sec)
                samples.getOrPut(n) { mutableListOf() } +=
                    if (rat == null) CellSample(t, null, null, null, null) else CellSample(t, rat, 100 + n, 1300 + n, 20_000L + n)
                if (rat == null) continue
                val key = TargetKey.CellSim(n).text
                val shift = if (rat != sim.rat) 8.0 else 0.0
                val primary = SurveyMetric.primaryFor(rat)
                readings += DemoReading(t, key, primary.code, primary.unit, rat, sim.primaryDbm + shift + noise(rnd, sim.spreadDb))
                SurveyMetric.secondaryFor(rat).firstOrNull()?.let { m ->
                    readings += DemoReading(t, key, m.code, m.unit, rat, secondaryCentre(m) + noise(rnd, 1.5))
                }
            }
            spot.wifiDbm?.let {
                readings += DemoReading(t, TargetKey.WifiConnected.text, SurveyMetric.WIFI_RSSI.code, SurveyMetric.WIFI_RSSI.unit, null, it + noise(rnd, 3.0))
            }
        }
        val events = samples.values.flatMap { list ->
            list.zipWithNext().mapNotNull { (a, b) ->
                when {
                    a.rat == b.rat -> null
                    b.rat == null -> b.elapsedNs to EventType.SERVICE_LOST
                    a.rat == null -> b.elapsedNs to EventType.SERVICE_REGAINED
                    else -> b.elapsedNs to EventType.MODE_CHANGE
                }
            }
        }.sortedBy { it.first }
        return DemoRows(samples.toSortedMap(), readings, events)
    }

    private fun ratAt(sim: DemoSim, sec: Int): Rat? = when {
        sim.rat == null -> null
        sim.noServiceSeconds?.contains(sec) == true -> null
        sim.fallToUmtsAtS != null && sec in sim.fallToUmtsAtS until sim.fallToUmtsAtS + FALL_LENGTH_S -> Rat.UMTS
        else -> sim.rat
    }

    private fun secondaryCentre(m: SurveyMetric): Double = when (m) {
        SurveyMetric.LTE_RSRQ -> -11.0
        SurveyMetric.NR_SS_SINR -> 12.0
        SurveyMetric.UMTS_ECNO -> -8.0
        else -> 0.0
    }

    /** Whole tenths of a dB, like a radio reports. */
    private fun noise(rnd: Random, spread: Double): Double = Math.round(rnd.nextDouble(-spread, spread) * 10) / 10.0
}
