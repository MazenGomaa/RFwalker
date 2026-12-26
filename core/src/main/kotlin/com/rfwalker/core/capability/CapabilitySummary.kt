package com.rfwalker.core.capability

/** One segment of the signal-bar strip. PENDING = the area's check has not finished yet. */
enum class SegmentState { HAS, MISSING, UNKNOWN, PENDING }

/** One strip line: segments in catalog order plus the short count text ("4 of 6", "everything", …). */
data class AreaSummary(
    val area: Area,
    val segments: List<SegmentState>,
    val has: Int,
    val total: Int,
    val unknown: Int,
    val countText: String,
)

/** Builds the signal-bar strip model (design 2026-12-03 section 4.2) from the check's decisions. Pure. */
object CapabilitySummary {
    private const val BT_OFF_SUFFIX = CapabilityReport.BLUETOOTH_OFF

    /**
     * Features decided (in part) from answers kept from an earlier check (F22-4), with the oldest such check's
     * wall-clock ms. Empty when nothing was carried.
     */
    fun carried(decisions: Map<Feature, Decision>?, carriedFromMs: Map<String, Long>): Map<Feature, Long> =
        decisions.orEmpty().mapNotNull { (f, d) ->
            d.keys.mapNotNull { carriedFromMs[it] }.minOrNull()?.let { f to it }
        }.toMap()

    fun of(decisions: Map<Feature, Decision>?, done: Set<Area>): List<AreaSummary> = Area.entries.map { area ->
        val features = Feature.entries.filter { it.area == area }
        if (decisions == null || area !in done) {
            AreaSummary(area, features.map { SegmentState.PENDING }, 0, features.size, 0, "checking…")
        } else {
            val ds = features.map { decisions[it] }
            val segments = ds.map {
                when (it?.supported) {
                    true -> SegmentState.HAS
                    false -> SegmentState.MISSING
                    null -> SegmentState.UNKNOWN
                }
            }
            val has = segments.count { it == SegmentState.HAS }
            val unknownDs = ds.filter { it?.supported == null }
            AreaSummary(area, segments, has, features.size, unknownDs.size, countText(has, features.size, unknownDs))
        }
    }

    /** How many features could not be checked only because Bluetooth was off (the first-run Bluetooth banner). */
    fun bluetoothOffCount(decisions: Map<Feature, Decision>?): Int =
        decisions.orEmpty().values.count { it.supported == null && it.reason.endsWith(BT_OFF_SUFFIX) }

    private fun countText(has: Int, total: Int, unknown: List<Decision?>): String {
        if (unknown.isEmpty() && has == total) return "everything"
        val base = "$has of $total"
        if (unknown.isEmpty()) return base
        val btOff = unknown.all { it != null && it.reason.endsWith(BT_OFF_SUFFIX) }
        return if (btOff) "$base, ${unknown.size} need Bluetooth on" else "$base, ${unknown.size} can't tell yet"
    }
}
