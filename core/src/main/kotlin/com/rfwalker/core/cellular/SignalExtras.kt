package com.rfwalker.core.cellular

import com.rfwalker.core.model.Rat

/**
 * Raw-value checks for the per-cell extras (build 10). A value outside the range the Android docs give is treated
 * like `UNAVAILABLE` and becomes null ("—"); the platform's own `toString()` in the raw dump still shows it.
 */
object SignalExtras {
    /** `CellInfo.getCellConnectionStatus`: 0 none, 1 primary serving, 2 secondary serving. Unknown → null. */
    const val CONNECTION_NONE = 0
    const val CONNECTION_PRIMARY = 1
    const val CONNECTION_SECONDARY = 2

    fun connectionStatus(raw: Int): Int? = raw.takeIf { it in CONNECTION_NONE..CONNECTION_SECONDARY }

    /** `CellSignalStrength.getLevel`: 0 (none) to 4 (great) bars. */
    fun level(raw: Int): Int? = raw.takeIf { it in 0..4 }

    /** `getAsuLevel`: GSM 0..31 (99 unknown), WCDMA -5..91 (255 unknown), LTE and NR 0..97 (99 unknown). */
    fun asu(rat: Rat, raw: Int): Int? {
        val range = when (rat) {
            Rat.GSM -> 0..31
            Rat.UMTS -> -5..91
            Rat.LTE, Rat.NR -> 0..97
            else -> return null
        }
        return raw.takeIf { it in range }
    }

    /** `CellSignalStrengthLte.getCqiTableIndex` (API 31): 1..6. */
    fun lteCqiTableIndex(raw: Int): Int? = raw.takeIf { it in 1..6 }

    /** `CellSignalStrengthNr.getCsiCqiTableIndex` (API 31): 1..3. */
    fun nrCsiCqiTableIndex(raw: Int): Int? = raw.takeIf { it in 1..3 }

    /** `CellSignalStrengthNr.getCsiCqiReport` (API 31): each CQI is 0..15; anything else is dropped. */
    fun csiCqiReport(raw: List<Int>): List<Int> = raw.filter { it in 0..15 }

    /** `CellSignalStrengthNr.getTimingAdvanceMicros` (API 34): 0..1282 µs. */
    fun nrTimingAdvanceMicros(raw: Int): Int? = raw.takeIf { it in 0..1282 }

    /** `SignalStrength.getTimestampMillis` (API 30, elapsed realtime). 0 or MAX means not given. */
    fun timestampMillis(raw: Long): Long? = raw.takeIf { it > 0 && it != Long.MAX_VALUE }
}
