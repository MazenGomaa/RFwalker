package com.rfwalker.core.gnss

import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssSatReading

/** One satellite in the bar chart: its signals side by side, highest frequency (L1/E1/B1) first. */
data class SatBars(val svid: Int, val signals: List<GnssSatReading>)

/** One constellation's block of satellites in the bar chart, labelled once underneath. */
data class ConstellationBars(val constellation: Constellation, val sats: List<SatBars>)

/** A rectangle in screen units, for label placement. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun intersects(o: Box) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}

/** Pure layout helpers for the GNSS charts (no drawing). */
object GnssChartLayout {
    /** Constellations in code order, satellites by number, each satellite's signals from high to low frequency. */
    fun groups(sats: List<GnssSatReading>): List<ConstellationBars> =
        sats.groupBy { it.constellation }.entries.sortedBy { it.key.code }.map { (c, list) ->
            ConstellationBars(
                c,
                list.groupBy { it.svid }.entries.sortedBy { it.key }.map { (svid, sigs) ->
                    SatBars(svid, sigs.sortedByDescending { it.carrierFreqHz ?: 0.0 })
                },
            )
        }

    /**
     * Where to put a label of [w] x [h] next to a dot of [radius] at ([x], [y]): right, left, above or below,
     * whichever is first clear of [occupied]. When none is clear the right side is used.
     */
    fun placeLabel(x: Float, y: Float, radius: Float, w: Float, h: Float, occupied: List<Box>, pad: Float = 2f): Box {
        val candidates = listOf(
            Box(x + radius + pad, y - h / 2, x + radius + pad + w, y + h / 2),
            Box(x - radius - pad - w, y - h / 2, x - radius - pad, y + h / 2),
            Box(x - w / 2, y - radius - pad - h, x + w / 2, y - radius - pad),
            Box(x - w / 2, y + radius + pad, x + w / 2, y + radius + pad + h),
        )
        return candidates.firstOrNull { c -> occupied.none { it.intersects(c) } } ?: candidates.first()
    }
}
