package com.rfwalker.core.gnss

import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssClockReading
import com.rfwalker.core.model.GnssMeasurementReading

/**
 * Labels for raw `GnssMeasurement` codes. Bit values are copies of the platform constants
 * (`GnssMeasurement.STATE_*`, `ADR_STATE_*`, `MULTIPATH_INDICATOR_*`); `PlatformConstantsTest` checks them.
 */
object GnssRawLabels {
    const val STATE_CODE_LOCK = 1
    const val STATE_BIT_SYNC = 2
    const val STATE_SUBFRAME_SYNC = 4
    const val STATE_TOW_DECODED = 8
    const val STATE_MSEC_AMBIGUOUS = 16
    const val STATE_SYMBOL_SYNC = 32
    const val STATE_GLO_STRING_SYNC = 64
    const val STATE_GLO_TOD_DECODED = 128
    const val STATE_BDS_D2_BIT_SYNC = 256
    const val STATE_BDS_D2_SUBFRAME_SYNC = 512
    const val STATE_GAL_E1BC_CODE_LOCK = 1024
    const val STATE_GAL_E1C_2ND_CODE_LOCK = 2048
    const val STATE_GAL_E1B_PAGE_SYNC = 4096
    const val STATE_SBAS_SYNC = 8192
    const val STATE_TOW_KNOWN = 16384
    const val STATE_GLO_TOD_KNOWN = 32768
    const val STATE_2ND_CODE_LOCK = 65536

    const val ADR_STATE_VALID = 1
    const val ADR_STATE_RESET = 2
    const val ADR_STATE_CYCLE_SLIP = 4
    const val ADR_STATE_HALF_CYCLE_RESOLVED = 8
    const val ADR_STATE_HALF_CYCLE_REPORTED = 16

    const val MULTIPATH_UNKNOWN = 0
    const val MULTIPATH_DETECTED = 1
    const val MULTIPATH_NOT_DETECTED = 2

    private val STATE_NAMES = listOf(
        STATE_CODE_LOCK to "code lock", STATE_BIT_SYNC to "bit sync", STATE_SUBFRAME_SYNC to "subframe sync",
        STATE_TOW_DECODED to "TOW decoded", STATE_MSEC_AMBIGUOUS to "ms ambiguous", STATE_SYMBOL_SYNC to "symbol sync",
        STATE_GLO_STRING_SYNC to "GLO string sync", STATE_GLO_TOD_DECODED to "GLO TOD decoded",
        STATE_BDS_D2_BIT_SYNC to "BDS D2 bit sync", STATE_BDS_D2_SUBFRAME_SYNC to "BDS D2 subframe sync",
        STATE_GAL_E1BC_CODE_LOCK to "GAL E1BC code lock", STATE_GAL_E1C_2ND_CODE_LOCK to "GAL E1C 2nd code lock",
        STATE_GAL_E1B_PAGE_SYNC to "GAL E1B page sync", STATE_SBAS_SYNC to "SBAS sync", STATE_TOW_KNOWN to "TOW known",
        STATE_GLO_TOD_KNOWN to "GLO TOD known", STATE_2ND_CODE_LOCK to "2nd code lock",
    )

    private val ADR_NAMES = listOf(
        ADR_STATE_VALID to "valid", ADR_STATE_RESET to "reset", ADR_STATE_CYCLE_SLIP to "cycle slip",
        ADR_STATE_HALF_CYCLE_RESOLVED to "half-cycle resolved", ADR_STATE_HALF_CYCLE_REPORTED to "half-cycle reported",
    )

    private fun bits(value: Int, names: List<Pair<Int, String>>, empty: String): List<String> {
        if (value == 0) return listOf(empty)
        val known = names.filter { (bit, _) -> value and bit != 0 }.map { it.second }
        val rest = names.fold(value) { acc, (bit, _) -> acc and bit.inv() }
        val unknown = (0 until 32).map { 1 shl it }.filter { rest and it != 0 }.map { "bit 0x${Integer.toHexString(it)}" }
        return known + unknown
    }

    /** Every set state bit, in bit order; unknown bits as hex. */
    fun state(state: Int): List<String> = bits(state, STATE_NAMES, "unknown")

    fun adrState(adrState: Int): List<String> = bits(adrState, ADR_NAMES, "none")

    fun multipath(code: Int): String = when (code) {
        MULTIPATH_UNKNOWN -> "unknown"
        MULTIPATH_DETECTED -> "detected"
        MULTIPATH_NOT_DETECTED -> "not detected"
        else -> "code $code"
    }

    /** True when the received satellite time is a full time of week (or GLONASS time of day). */
    fun hasFullTime(c: Constellation, state: Int): Boolean = when (c) {
        Constellation.GLONASS -> state and (STATE_GLO_TOD_DECODED or STATE_GLO_TOD_KNOWN) != 0
        else -> state and (STATE_TOW_DECODED or STATE_TOW_KNOWN) != 0
    }

    /** One short word for the table: how far the receiver has synchronised (TOW / TOD, subframe, bit, code). */
    fun timeLevel(c: Constellation, state: Int): String = when {
        hasFullTime(c, state) -> if (c == Constellation.GLONASS) "TOD" else "TOW"
        state and (STATE_SUBFRAME_SYNC or STATE_GLO_STRING_SYNC or STATE_BDS_D2_SUBFRAME_SYNC or STATE_GAL_E1B_PAGE_SYNC or STATE_SBAS_SYNC) != 0 -> "subframe"
        state and (STATE_BIT_SYNC or STATE_BDS_D2_BIT_SYNC or STATE_SYMBOL_SYNC) != 0 -> "bit"
        state and (STATE_CODE_LOCK or STATE_GAL_E1BC_CODE_LOCK or STATE_GAL_E1C_2ND_CODE_LOCK or STATE_2ND_CODE_LOCK) != 0 -> "code"
        else -> "—"
    }
}

/**
 * Values derived from raw measurements (shown marked "derived", never stored).
 *
 * Pseudorange follows the method of Google's GNSS measurement tools: receiver time
 * tRx = timeNanos + timeOffsetNanos − (fullBiasNanos + biasNanos), in GPS time; then per system
 * GPS/QZSS/Galileo/NavIC: tRx mod week; BeiDou: (tRx − 14 s) mod week; GLONASS: (tRx + 3 h − leap seconds) mod day.
 * Pseudorange = (tRx − receivedSvTime) × c, after a week/day rollover fix. Only when the state says the satellite
 * time is a full TOW/TOD and the clock has a full bias; SBAS is not derived.
 */
object GnssRawMath {
    const val C_MPS = 299_792_458.0
    const val WEEK_NS = 604_800L * 1_000_000_000L
    const val DAY_NS = 86_400L * 1_000_000_000L
    private const val BDS_OFFSET_NS = 14L * 1_000_000_000L
    private const val GLO_OFFSET_NS = 3L * 3_600L * 1_000_000_000L

    /** GPS−UTC leap seconds since 2017-01-01; used for GLONASS only when the chip does not report its own. */
    const val CURRENT_LEAP_SECONDS = 18

    /** Plausible pseudorange window: below 1,000 km or above 100,000 km means the clock is not set yet. */
    private const val MIN_PR_M = 1.0e6
    private const val MAX_PR_M = 1.0e8

    /** Doppler shift (Hz) = −PRR × f / c. Null without a carrier frequency (never an assumed L1). */
    fun dopplerHz(m: GnssMeasurementReading): Double? = m.carrierFreqHz?.let { -m.pseudorangeRateMps * it / C_MPS }

    fun leapSecondsUsed(clock: GnssClockReading): Int = clock.leapSecond ?: CURRENT_LEAP_SECONDS

    fun pseudorangeM(m: GnssMeasurementReading, clock: GnssClockReading): Double? {
        val fullBias = clock.fullBiasNanos ?: return null
        val c = m.constellation
        if (c == Constellation.SBAS || c == Constellation.UNKNOWN) return null
        if (!GnssRawLabels.hasFullTime(c, m.state)) return null
        // Whole nanoseconds in Long (a Double near 1e18 ns loses ~100 ns), the fractions separately.
        val rxWholeNs = clock.timeNanos - fullBias
        val rxFracNs = m.timeOffsetNs - (clock.biasNs ?: 0.0)
        val (rxNs, period) = when (c) {
            Constellation.GLONASS ->
                (rxWholeNs + GLO_OFFSET_NS - leapSecondsUsed(clock) * 1_000_000_000L).mod(DAY_NS) to DAY_NS
            Constellation.BEIDOU -> (rxWholeNs - BDS_OFFSET_NS).mod(WEEK_NS) to WEEK_NS
            else -> rxWholeNs.mod(WEEK_NS) to WEEK_NS
        }
        var travelNs = (rxNs - m.receivedSvTimeNs).toDouble() + rxFracNs
        if (travelNs > period / 2) travelNs -= period
        if (travelNs < -period / 2) travelNs += period
        val pr = travelNs * 1e-9 * C_MPS
        return pr.takeIf { it in MIN_PR_M..MAX_PR_M }
    }
}
