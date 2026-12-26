package com.rfwalker.core.source

import com.rfwalker.core.format.JsonText
import kotlin.math.roundToLong

/**
 * The user's link rates (Settings > Rates & sources, build 23a). Defaults = the rates before 23a. Intervals are whole
 * seconds, cellular at least [CELL_FLOOR_MS], Wi-Fi link at least [LINK_FLOOR_MS], none above [MAX_MS].
 * [lowPowerScans] = a low-power recording still starts Wi-Fi scans.
 */
data class RateSettings(
    val cellNormalMs: Long = 2_000,
    val cellLowMs: Long = 5_000,
    val linkNormalMs: Long = 1_000,
    val linkLowMs: Long = 5_000,
    val lowPowerScans: Boolean = false,
) {
    fun coerced(): RateSettings = copy(
        cellNormalMs = clamp(cellNormalMs, CELL_FLOOR_MS),
        cellLowMs = clamp(cellLowMs, CELL_FLOOR_MS),
        linkNormalMs = clamp(linkNormalMs, LINK_FLOOR_MS),
        linkLowMs = clamp(linkLowMs, LINK_FLOOR_MS),
    )

    fun toJson(): String = JsonText.obj(
        "cellNormalMs" to cellNormalMs,
        "cellLowMs" to cellLowMs,
        "linkNormalMs" to linkNormalMs,
        "linkLowMs" to linkLowMs,
        "lowPowerScans" to lowPowerScans,
    )

    companion object {
        const val CELL_FLOOR_MS = 2_000L
        const val LINK_FLOOR_MS = 1_000L
        const val MAX_MS = 60_000L

        private fun clamp(ms: Long, floorMs: Long): Long =
            ((ms / 1_000.0).roundToLong() * 1_000L).coerceIn(floorMs, MAX_MS)

        /** Never throws: null or garbage gives the defaults; a missing or wrong-typed field keeps its default. */
        fun parse(json: String?): RateSettings {
            val o = json?.let { JsonText.parseObject(it) } ?: return RateSettings()
            val d = RateSettings()
            fun ms(key: String, def: Long) = (o[key] as? Double)?.takeIf { it.isFinite() }?.roundToLong() ?: def
            return RateSettings(
                cellNormalMs = ms("cellNormalMs", d.cellNormalMs),
                cellLowMs = ms("cellLowMs", d.cellLowMs),
                linkNormalMs = ms("linkNormalMs", d.linkNormalMs),
                linkLowMs = ms("linkLowMs", d.linkLowMs),
                lowPowerScans = o["lowPowerScans"] as? Boolean ?: d.lowPowerScans,
            ).coerced()
        }
    }
}

/**
 * Source rates for normal and low-power recording (design: "Rates, low-power"). [fast] = the owner pressed
 * **Faster while open** on that source's screen: the normal rate even in low-power, until the screen is left.
 * BLE and GNSS are not held by a low-power recording, so they need no rate here.
 */
object RatePolicy {
    private fun slow(lowPower: Boolean, fast: Boolean) = lowPower && !fast

    fun cellularMs(r: RateSettings, lowPower: Boolean, fast: Boolean): Long =
        if (slow(lowPower, fast)) r.cellLowMs else r.cellNormalMs

    fun wifiLinkMs(r: RateSettings, lowPower: Boolean, fast: Boolean): Long =
        if (slow(lowPower, fast)) r.linkLowMs else r.linkNormalMs

    /** Low-power starts no Wi-Fi scans unless [RateSettings.lowPowerScans]; scans other apps trigger are still used. */
    fun wifiScans(r: RateSettings, lowPower: Boolean, fast: Boolean): Boolean =
        if (slow(lowPower, fast)) r.lowPowerScans else true
}
