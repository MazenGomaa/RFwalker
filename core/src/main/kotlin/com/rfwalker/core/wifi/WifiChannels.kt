package com.rfwalker.core.wifi

import com.rfwalker.core.model.WifiApReading

enum class WifiBand(val label: String) { GHZ_2_4("2.4 GHz"), GHZ_5("5 GHz"), GHZ_6("6 GHz") }

/** Frequency range of one AP in MHz, [lowMhz, highMhz]. 80+80 gives two segments. */
data class FreqSpan(val lowMhz: Double, val highMhz: Double) {
    val widthMhz: Double get() = highMhz - lowMhz
    fun overlapMhz(o: FreqSpan): Double = (minOf(highMhz, o.highMhz) - maxOf(lowMhz, o.lowMhz)).coerceAtLeast(0.0)
}

object WifiChannels {
    const val WIDTH_20 = 0
    const val WIDTH_40 = 1
    const val WIDTH_80 = 2
    const val WIDTH_160 = 3
    const val WIDTH_80_80 = 4
    const val WIDTH_320 = 5

    fun bandOf(freqMhz: Int): WifiBand? = when (freqMhz) {
        in 2400..2500 -> WifiBand.GHZ_2_4
        in 5150..5895 -> WifiBand.GHZ_5
        in 5925..7125 -> WifiBand.GHZ_6
        else -> null
    }

    /** Channel number for a primary frequency, or null when outside the known bands. */
    fun channelOf(freqMhz: Int): Int? = when {
        freqMhz == 2484 -> 14
        freqMhz in 2412..2472 && (freqMhz - 2407) % 5 == 0 -> (freqMhz - 2407) / 5
        freqMhz in 5150..5895 && freqMhz % 5 == 0 -> (freqMhz - 5000) / 5
        freqMhz == 5935 -> 2
        freqMhz in 5955..7115 && (freqMhz - 5950) % 5 == 0 -> (freqMhz - 5950) / 5
        else -> null
    }

    /** Primary frequency of a channel in a band (inverse of [channelOf]). */
    fun freqOf(band: WifiBand, channel: Int): Int = when (band) {
        WifiBand.GHZ_2_4 -> if (channel == 14) 2484 else 2407 + 5 * channel
        WifiBand.GHZ_5 -> 5000 + 5 * channel
        WifiBand.GHZ_6 -> if (channel == 2) 5935 else 5950 + 5 * channel
    }

    /** 5 GHz DFS channels 52-144 (radar detection required). */
    fun isDfs(freqMhz: Int): Boolean = bandOf(freqMhz) == WifiBand.GHZ_5 && channelOf(freqMhz) in 52..144

    fun widthMhz(code: Int): Int? = when (code) {
        WIDTH_20 -> 20
        WIDTH_40 -> 40
        WIDTH_80, WIDTH_80_80 -> 80 // each segment of 80+80
        WIDTH_160 -> 160
        WIDTH_320 -> 320
        else -> null
    }

    /**
     * Occupied spans. With no usable center frequency (0, or a width the platform did not give)
     * the AP is assumed to be 20 MHz around its primary channel.
     */
    fun occupiedSpans(freqMhz: Int, widthCode: Int, center0Mhz: Int, center1Mhz: Int): List<FreqSpan> {
        val w = widthMhz(widthCode)
        if (center0Mhz <= 0 || w == null || widthCode == WIDTH_20) return listOf(around(freqMhz, 20))
        val first = around(center0Mhz, w)
        return if (widthCode == WIDTH_80_80 && center1Mhz > 0) listOf(first, around(center1Mhz, 80)) else listOf(first)
    }

    fun occupiedSpans(ap: WifiApReading): List<FreqSpan> =
        occupiedSpans(ap.freqMhz.value.toInt(), ap.channelWidthCode, ap.centerFreq0Mhz, ap.centerFreq1Mhz)

    private fun around(centerMhz: Int, widthMhz: Int) =
        FreqSpan(centerMhz - widthMhz / 2.0, centerMhz + widthMhz / 2.0)
}
