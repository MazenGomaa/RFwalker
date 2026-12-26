package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.Rat
import com.rfwalker.core.units.Mhz

/** Band, channel and frequency text for one cell, all derived from the raw identity. Null parts are shown as "—". */
data class ChannelSummary(
    /** "B3", "n78", "GSM 900", or several candidates joined with " / " when the channel number is ambiguous. */
    val bandLabel: String?,
    val channelName: String,
    val channel: Int?,
    val dlMhz: Mhz?,
)

object ChannelLabels {
    /**
     * PCS 1900 is used only in ITU Region 2 (the Americas: MCC 3xx and 7xx). Elsewhere ARFCN 512-810 is DCS 1800.
     * [mcc] is the cell's own MCC, or the SIM's when the cell has none (neighbour cells). Null keeps both candidates.
     */
    fun resolveGsm(candidates: List<GsmArfcn.Candidate>, mcc: String?): List<GsmArfcn.Candidate> {
        if (candidates.size < 2) return candidates
        val first = mcc?.trim()?.takeIf { it.length == 3 && it.all(Char::isDigit) }?.first() ?: return candidates
        val americas = first == '3' || first == '7'
        val keep = candidates.filter { (it.band == GsmArfcn.Band.PCS1900) == americas }
        return keep.ifEmpty { candidates }
    }

    /** [simMcc] is used for cells that report no MCC of their own (neighbours), to settle DCS 1800 vs PCS 1900. */
    fun summarize(id: CellIdentity, simMcc: String? = null): ChannelSummary {
        val ch = id.channel
        return when (id.rat) {
            Rat.LTE -> {
                val t = ch?.let { Earfcn.lookup(it) }
                val band = id.bands.firstOrNull() ?: t?.band
                // Only trust the table frequency when it agrees with the band the API reported.
                val freq = t?.takeIf { id.bands.isEmpty() || it.band in id.bands }?.dlMhz
                ChannelSummary(band?.let { "B$it" }, "EARFCN", ch, freq)
            }
            Rat.NR -> {
                val bands = id.bands.ifEmpty { ch?.let { NrArfcn.bandCandidates(it) }.orEmpty() }
                ChannelSummary(
                    bands.takeIf { it.isNotEmpty() }?.joinToString(" / ") { "n$it" },
                    "NR-ARFCN", ch, ch?.let { NrArfcn.frequencyMhz(it) },
                )
            }
            Rat.UMTS -> {
                val t = ch?.let { Uarfcn.lookup(it) }
                ChannelSummary(t?.let { "B${it.band}" }, "UARFCN", ch, t?.dlMhz)
            }
            Rat.GSM -> {
                val c = resolveGsm(ch?.let { GsmArfcn.candidates(it) }.orEmpty(), id.mcc ?: simMcc)
                ChannelSummary(
                    c.takeIf { it.isNotEmpty() }?.joinToString(" / ") { it.band.label },
                    "ARFCN", ch,
                    c.singleOrNull()?.dlMhz, // two candidates means no single frequency
                )
            }
        }
    }
}

/** Rolling window of (time, value) points for a sparkline. Old points fall out; out-of-order points are ignored. */
class TimedSeries(private val windowNs: Long, private val minSpacingNs: Long = 0L) {
    data class Point(val tNs: Long, val value: Double)

    private val points = ArrayList<Point>()

    init { require(windowNs > 0) { "windowNs must be > 0" } }

    fun add(tNs: Long, value: Double) {
        val last = points.lastOrNull()
        if (last != null && (tNs < last.tNs || tNs - last.tNs < minSpacingNs)) return
        points.add(Point(tNs, value))
        val cutoff = tNs - windowNs
        while (points.isNotEmpty() && points.first().tNs < cutoff) points.removeAt(0)
    }

    fun snapshot(): List<Point> = points.toList()
    fun clear() = points.clear()
}
