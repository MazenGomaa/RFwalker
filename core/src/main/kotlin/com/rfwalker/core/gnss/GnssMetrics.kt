package com.rfwalker.core.gnss

import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssSatReading

/** The two band groups the spec cares about (06-gnss.md). Anything else is [OTHER]; no frequency is [UNKNOWN]. */
enum class GnssBand(val label: String) {
    L1("L1/E1/B1"),
    L5("L5/E5a/B2a"),
    OTHER("other"),
    UNKNOWN("—"),
}

object GnssBands {
    /** L1 group: GPS/Galileo/QZSS/SBAS/BeiDou B1C 1575.42, BeiDou B1I 1561.098, GLONASS G1 1598–1606 MHz. */
    private val L1_RANGE_MHZ = 1559.0..1610.0

    /** L5 group: GPS/QZSS/SBAS/NavIC L5, Galileo E5a, BeiDou B2a, all centred on 1176.45 MHz (±12 MHz). */
    private val L5_RANGE_MHZ = 1164.0..1189.0

    fun of(carrierFreqHz: Double?): GnssBand {
        val mhz = carrierFreqHz?.div(1e6) ?: return GnssBand.UNKNOWN
        return when (mhz) {
            in L1_RANGE_MHZ -> GnssBand.L1
            in L5_RANGE_MHZ -> GnssBand.L5
            else -> GnssBand.OTHER
        }
    }

    private class Sig(val mhz: Double, val name: String)

    private val SIGNALS: Map<Constellation, List<Sig>> = mapOf(
        Constellation.GPS to listOf(Sig(1575.42, "L1"), Sig(1227.60, "L2"), Sig(1176.45, "L5")),
        Constellation.QZSS to listOf(Sig(1575.42, "L1"), Sig(1227.60, "L2"), Sig(1176.45, "L5"), Sig(1278.75, "L6")),
        Constellation.SBAS to listOf(Sig(1575.42, "L1"), Sig(1176.45, "L5")),
        Constellation.GALILEO to listOf(Sig(1575.42, "E1"), Sig(1176.45, "E5a"), Sig(1207.14, "E5b"), Sig(1278.75, "E6")),
        Constellation.BEIDOU to listOf(
            Sig(1561.098, "B1I"), Sig(1575.42, "B1C"), Sig(1176.45, "B2a"), Sig(1207.14, "B2I/B2b"), Sig(1268.52, "B3I"),
        ),
        Constellation.IRNSS to listOf(Sig(1176.45, "L5"), Sig(2492.028, "S")),
        Constellation.GLONASS to listOf(Sig(1202.025, "L3OC")),
    )

    /**
     * The signal name for this constellation and carrier frequency ("L1", "E5a", "B1I", "G1"), or null when the
     * frequency is missing or matches no known signal. GLONASS G1/G2 are FDMA: 1602 + k·0.5625 and
     * 1246 + k·0.4375 MHz, k = −7…6.
     */
    fun signalName(constellation: Constellation, carrierFreqHz: Double?): String? {
        val mhz = carrierFreqHz?.div(1e6) ?: return null
        if (constellation == Constellation.GLONASS) {
            if (mhz in 1597.5..1606.0) return "G1"
            if (mhz in 1242.5..1249.1) return "G2"
        }
        return SIGNALS[constellation]?.firstOrNull { kotlin.math.abs(it.mhz - mhz) <= 1.0 }?.name
    }
}

/**
 * Quality classes on top-4 C/N0 (06-gnss.md), cut by the user's GNSS thresholds (defaults ≥ 38 excellent, 30–38 good,
 * 22–30 fair, < 22 poor); none without satellites.
 */
enum class GnssQuality(val label: String) {
    EXCELLENT("Excellent"), GOOD("Good"), FAIR("Fair"), POOR("Poor"), NONE("No satellites");

    companion object {
        fun of(top4Cn0DbHz: Double?, t: Thresholds): GnssQuality = when {
            top4Cn0DbHz == null -> NONE
            top4Cn0DbHz >= t.excellent -> EXCELLENT
            top4Cn0DbHz >= t.good -> GOOD
            top4Cn0DbHz >= t.fair -> FAIR
            else -> POOR
        }
    }
}

data class ConstellationCount(val visible: Int, val used: Int, val listed: Int)

/**
 * Summary of one GNSS update (06-gnss.md). Satellites are counted once each (constellation + SVID), even when a
 * dual-frequency phone lists two signals for one satellite. "Visible" means at least one signal with C/N0 > 0;
 * "listed" is everything the status reported (the engine also lists satellites it only predicts from the almanac).
 * [top4Cn0DbHz] is the mean of the strongest signal of the 4 strongest satellites; with fewer than 4 visible it is
 * the mean of those there are ([top4Count] says how many).
 */
data class GnssSummary(
    val signalsListed: Int,
    val satsListed: Int,
    val satsVisible: Int,
    val satsUsed: Int,
    val top4Cn0DbHz: Double?,
    val top4Count: Int,
    val maxCn0DbHz: Double?,
    val perConstellation: Map<Constellation, ConstellationCount>,
    val l5Signals: Int,
    val hasFix: Boolean,
    val accuracyM: Float?,
    val fixAgeNs: Long?,
) {

    companion object {
        /** A fix older than this is "no fix" (the engine stops sending locations when it loses the fix). */
        const val FIX_STALE_NS = 5_000_000_000L

        fun of(sats: List<GnssSatReading>, fix: GnssFixReading?, nowElapsedNs: Long): GnssSummary {
            val bySat = sats.groupBy { it.constellation to it.svid }
            // Strongest C/N0 per satellite; 0 means "not received".
            val bestPerSat = bySat.mapValues { (_, sigs) -> sigs.maxOf { it.cn0DbHz?.value ?: 0.0 } }
            val visible = bestPerSat.filterValues { it > 0.0 }
            val top = visible.values.sortedDescending().take(4)
            val per = bySat.entries.groupBy { it.key.first }.mapValues { (_, entries) ->
                ConstellationCount(
                    visible = entries.count { (bestPerSat[it.key] ?: 0.0) > 0.0 },
                    used = entries.count { e -> e.value.any { it.usedInFix } },
                    listed = entries.size,
                )
            }
            val fixAge = fix?.let { (nowElapsedNs - it.fixElapsedNs).coerceAtLeast(0) }
            val fresh = fixAge != null && fixAge <= FIX_STALE_NS
            return GnssSummary(
                signalsListed = sats.size,
                satsListed = bySat.size,
                satsVisible = visible.size,
                satsUsed = bySat.values.count { sigs -> sigs.any { it.usedInFix } },
                top4Cn0DbHz = if (top.isEmpty()) null else top.average(),
                top4Count = top.size,
                maxCn0DbHz = visible.values.maxOrNull(),
                perConstellation = per,
                l5Signals = sats.count { GnssBands.of(it.carrierFreqHz) == GnssBand.L5 },
                hasFix = fresh,
                accuracyM = if (fresh) fix?.horizontalAccuracyM else null,
                fixAgeNs = fixAge,
            )
        }
    }
}
