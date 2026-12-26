package com.rfwalker.core.cellular

/**
 * Smooths the "4G+" badge. Carrier aggregation is switched on and off by the network every few seconds, so the
 * override flips between LTE_CA and NONE and the badge flickers. Display rule: "4G+" shows as soon as it is reported,
 * and stays until [holdMs] have passed without it. Every other change shows at once. Only the badge is smoothed;
 * the raw override, the raw dump and the logged mode events are untouched.
 */
class ModeHold(private val holdMs: Long = 5_000L) {
    private var lastPlusAtMs: Long? = null

    fun apply(label: ModeLabel?, nowMs: Long): ModeLabel? {
        if (label == ModeLabel.G4_PLUS) {
            lastPlusAtMs = nowMs
            return label
        }
        val last = lastPlusAtMs
        if (label == ModeLabel.G4 && last != null && nowMs - last in 0 until holdMs) return ModeLabel.G4_PLUS
        if (label != ModeLabel.G4) lastPlusAtMs = null // left LTE (5G, 3G, no service): forget the hold
        return label
    }
}
