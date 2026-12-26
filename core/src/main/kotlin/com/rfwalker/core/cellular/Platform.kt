package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.units.Db

/** `CellInfo.UNAVAILABLE` (Int.MAX_VALUE) and `UNAVAILABLE_LONG` (Long.MAX_VALUE) map to null. */
object Unavailable {
    const val INT = Int.MAX_VALUE
    const val LONG = Long.MAX_VALUE
    fun int(v: Int): Int? = if (v == INT) null else v
    fun long(v: Long): Long? = if (v == LONG) null else v
}

/** LTE RSSNR: dB on current Android, 0.1 dB on some older modems. Anything outside -20..30 dB is rejected. */
object Rssnr {
    val VALID_DB = -20.0..30.0
    data class Result(val db: Db, val wasTenthsOfDb: Boolean)

    fun normalize(raw: Int): Result? {
        if (raw == Unavailable.INT) return null
        if (raw.toDouble() in VALID_DB) return Result(Db(raw.toDouble()), false)
        val tenths = raw / 10.0
        if (tenths in VALID_DB) return Result(Db(tenths), true)
        return null
    }
}

enum class ModeLabel(val text: String) {
    G2("2G"), G3("3G"), G4("4G"), G4_PLUS("4G+"), NR_NSA("5G NSA"), NR_SA("5G SA")
}

object Mode {
    /**
     * Mode from the registered cells and the phone's own display override.
     * - registered NR and no registered LTE -> 5G SA
     * - registered LTE and override NR_NSA / NR_ADVANCED -> 5G NSA (what the phone shows as a 5G icon)
     * - registered LTE and carrier aggregation reported by the API -> 4G+: override LTE_CA / LTE_ADVANCED_PRO, a
     *   secondary serving cell, or 2+ cell bandwidths ([ca], see `CarrierAggregation`; only reported, never inferred)
     * Returns null when no cell is registered.
     */
    fun label(
        cells: List<CellObservation>,
        override: DisplayOverride,
        ca: CarrierAggregation.View? = null,
    ): ModeLabel? {
        val registered = cells.filter { it.isRegistered }.map { it.identity.rat }.toSet()
        return when {
            Rat.NR in registered && Rat.LTE !in registered -> ModeLabel.NR_SA
            Rat.LTE in registered -> when (override) {
                DisplayOverride.NR_NSA, DisplayOverride.NR_ADVANCED -> ModeLabel.NR_NSA
                DisplayOverride.LTE_CA, DisplayOverride.LTE_ADVANCED_PRO -> ModeLabel.G4_PLUS
                DisplayOverride.NONE -> if (ca?.isCa == true) ModeLabel.G4_PLUS else ModeLabel.G4
            }
            Rat.NR in registered -> ModeLabel.NR_SA
            Rat.UMTS in registered -> ModeLabel.G3
            Rat.GSM in registered -> ModeLabel.G2
            else -> null
        }
    }
}
