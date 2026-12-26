package com.rfwalker.core.cellular

import com.rfwalker.core.units.Mhz

/** Result of a channel-number lookup. [ulMhz] is null for DL-only bands; TDD bands have ulMhz == dlMhz. */
data class ChannelInfo(val band: Int, val dlMhz: Mhz, val ulMhz: Mhz?, val isTdd: Boolean)

/**
 * LTE EARFCN -> band and frequency, 3GPP TS 36.101 Table 5.7.3-1.
 * Row = band, F_DL_low (MHz), N_Offs-DL, last N_DL, F_UL_low (MHz, null = no UL), N_Offs-UL.
 * TDD bands (33-53) share DL and UL. DL EARFCN ranges do not overlap between bands.
 */
object Earfcn {
    private class Row(
        val band: Int,
        val dlLow: Double,
        val nOffsDl: Int,
        val lastDl: Int,
        val ulLow: Double?,
        val tdd: Boolean = false,
    )

    private val rows = listOf(
        Row(1, 2110.0, 0, 599, 1920.0),
        Row(2, 1930.0, 600, 1199, 1850.0),
        Row(3, 1805.0, 1200, 1949, 1710.0),
        Row(4, 2110.0, 1950, 2399, 1710.0),
        Row(5, 869.0, 2400, 2649, 824.0),
        Row(6, 875.0, 2650, 2749, 830.0),
        Row(7, 2620.0, 2750, 3449, 2500.0),
        Row(8, 925.0, 3450, 3799, 880.0),
        Row(9, 1844.9, 3800, 4149, 1749.9),
        Row(10, 2110.0, 4150, 4749, 1710.0),
        Row(11, 1475.9, 4750, 4949, 1427.9),
        Row(12, 729.0, 5010, 5179, 699.0),
        Row(13, 746.0, 5180, 5279, 777.0),
        Row(14, 758.0, 5280, 5379, 788.0),
        Row(17, 734.0, 5730, 5849, 704.0),
        Row(18, 860.0, 5850, 5999, 815.0),
        Row(19, 875.0, 6000, 6149, 830.0),
        Row(20, 791.0, 6150, 6449, 832.0),
        Row(21, 1495.9, 6450, 6599, 1447.9),
        Row(22, 3510.0, 6600, 7399, 3410.0),
        Row(23, 2180.0, 7500, 7699, 2000.0),
        Row(24, 1525.0, 7700, 8039, 1626.5),
        Row(25, 1930.0, 8040, 8689, 1850.0),
        Row(26, 859.0, 8690, 9039, 814.0),
        Row(27, 852.0, 9040, 9209, 807.0),
        Row(28, 758.0, 9210, 9659, 703.0),
        Row(29, 717.0, 9660, 9769, null),
        Row(30, 2350.0, 9770, 9869, 2305.0),
        Row(31, 462.5, 9870, 9919, 452.5),
        Row(32, 1452.0, 9920, 10359, null),
        Row(33, 1900.0, 36000, 36199, null, true),
        Row(34, 2010.0, 36200, 36349, null, true),
        Row(35, 1850.0, 36350, 36949, null, true),
        Row(36, 1930.0, 36950, 37549, null, true),
        Row(37, 1910.0, 37550, 37749, null, true),
        Row(38, 2570.0, 37750, 38249, null, true),
        Row(39, 1880.0, 38250, 38649, null, true),
        Row(40, 2300.0, 38650, 39649, null, true),
        Row(41, 2496.0, 39650, 41589, null, true),
        Row(42, 3400.0, 41590, 43589, null, true),
        Row(43, 3600.0, 43590, 45589, null, true),
        Row(44, 703.0, 45590, 46589, null, true),
        Row(45, 1447.0, 46590, 46789, null, true),
        Row(46, 5150.0, 46790, 54539, null, true),
        Row(47, 5855.0, 54540, 55239, null, true),
        Row(48, 3550.0, 55240, 56739, null, true),
        Row(49, 3550.0, 56740, 58239, null, true),
        Row(50, 1432.0, 58240, 59089, null, true),
        Row(51, 1427.0, 59090, 59139, null, true),
        Row(52, 3300.0, 59140, 60139, null, true),
        Row(53, 2483.5, 60140, 60254, null, true),
        Row(65, 2110.0, 65536, 66435, 1920.0),
        Row(66, 2110.0, 66436, 67335, 1710.0),
        Row(67, 738.0, 67336, 67535, null),
        Row(68, 753.0, 67536, 67835, 698.0),
        Row(69, 2570.0, 67836, 68335, null),
        Row(70, 1995.0, 68336, 68585, 1695.0),
        Row(71, 617.0, 68586, 68935, 663.0),
        Row(72, 461.0, 68936, 68985, 451.0),
        Row(73, 460.0, 68986, 69035, 450.0),
        Row(74, 1475.0, 69036, 69465, 1427.0),
        Row(75, 1432.0, 69466, 70315, null),
        Row(76, 1427.0, 70316, 70365, null),
        Row(85, 728.0, 70366, 70545, 698.0),
        Row(87, 420.0, 70546, 70595, 410.0),
        Row(88, 422.0, 70596, 70645, 412.0),
    )

    /** Bands this table covers, in ascending order. */
    val bands: List<Int> get() = rows.map { it.band }

    /** Band and frequencies for a downlink EARFCN, or null if it is outside every known band. */
    fun lookup(earfcn: Int): ChannelInfo? {
        val r = rows.firstOrNull { earfcn >= it.nOffsDl && earfcn <= it.lastDl } ?: return null
        val step = 0.1 * (earfcn - r.nOffsDl)
        val dl = r.dlLow + step
        val ul = when {
            r.tdd -> dl
            r.ulLow != null -> r.ulLow + step
            else -> null
        }
        return ChannelInfo(r.band, Mhz(dl), ul?.let { Mhz(it) }, r.tdd)
    }

    /** First to last downlink EARFCN of [band], or null for an unknown band. */
    fun dlRange(band: Int): IntRange? = rows.firstOrNull { it.band == band }?.let { it.nOffsDl..it.lastDl }
}

/** NR-ARFCN <-> frequency, 3GPP TS 38.104 section 5.4.2.1 global frequency raster. */
object NrArfcn {
    const val MAX = 3_279_165

    fun frequencyMhz(nrarfcn: Int): Mhz? {
        val f = when (nrarfcn) {
            in 0..599_999 -> 0.005 * nrarfcn
            in 600_000..2_016_666 -> 3000.0 + 0.015 * (nrarfcn - 600_000)
            in 2_016_667..MAX -> 24250.08 + 0.060 * (nrarfcn - 2_016_667)
            else -> return null
        }
        return if (f > 0.0) Mhz(f) else null
    }

    /** Nearest raster point for a frequency; null outside 0-100 GHz. */
    fun fromFrequencyMhz(mhz: Double): Int? = when {
        mhz <= 0.0 -> null
        mhz < 3000.0 -> Math.round(mhz / 0.005).toInt()
        mhz < 24250.08 -> 600_000 + Math.round((mhz - 3000.0) / 0.015).toInt()
        mhz <= 100_000.0 -> 2_016_667 + Math.round((mhz - 24250.08) / 0.060).toInt()
        else -> null
    }

    private class NrBand(val number: Int, val dlLowMhz: Double, val dlHighMhz: Double)

    // Downlink ranges, TS 38.104 Table 5.2-1. The API's own `bands` field wins when present.
    private val bands = listOf(
        NrBand(1, 2110.0, 2170.0), NrBand(2, 1930.0, 1990.0), NrBand(3, 1805.0, 1880.0),
        NrBand(5, 869.0, 894.0), NrBand(7, 2620.0, 2690.0), NrBand(8, 925.0, 960.0),
        NrBand(20, 791.0, 821.0), NrBand(28, 758.0, 803.0), NrBand(38, 2570.0, 2620.0),
        NrBand(40, 2300.0, 2400.0), NrBand(41, 2496.0, 2690.0), NrBand(77, 3300.0, 4200.0),
        NrBand(78, 3300.0, 3800.0), NrBand(79, 4400.0, 5000.0),
    )

    /** All table bands whose downlink range contains [nrarfcn]. Several can match (n77 contains n78). */
    fun bandCandidates(nrarfcn: Int): List<Int> {
        val f = frequencyMhz(nrarfcn)?.value ?: return emptyList()
        return bands.filter { f >= it.dlLowMhz && f <= it.dlHighMhz }.map { it.number }
    }
}

/** GSM ARFCN -> frequency, 3GPP TS 45.005 table 2. */
object GsmArfcn {
    enum class Band(val label: String) {
        GSM850("GSM 850"), GSM900("GSM 900"), EGSM900("E-GSM 900"), DCS1800("DCS 1800"), PCS1900("PCS 1900")
    }

    data class Candidate(val band: Band, val ulMhz: Mhz, val dlMhz: Mhz)

    /**
     * Every band the ARFCN is valid in. Channels 512-810 exist in both DCS 1800 and PCS 1900, and the cell
     * identity does not say which, so callers must not show a single frequency when two candidates come back.
     */
    fun candidates(arfcn: Int): List<Candidate> {
        val out = mutableListOf<Candidate>()
        fun add(b: Band, ul: Double, split: Double) {
            out.add(Candidate(b, Mhz(ul), Mhz(ul + split)))
        }
        if (arfcn in 128..251) add(Band.GSM850, 824.2 + 0.2 * (arfcn - 128), 45.0)
        if (arfcn in 0..124) add(Band.GSM900, 890.0 + 0.2 * arfcn, 45.0)
        if (arfcn in 975..1023) add(Band.EGSM900, 890.0 + 0.2 * (arfcn - 1024), 45.0)
        if (arfcn in 512..885) add(Band.DCS1800, 1710.2 + 0.2 * (arfcn - 512), 95.0)
        if (arfcn in 512..810) add(Band.PCS1900, 1850.2 + 0.2 * (arfcn - 512), 80.0)
        return out
    }
}

/** UMTS UARFCN (general channels) -> downlink frequency, 3GPP TS 25.101 section 5.4.4. */
object Uarfcn {
    data class Result(val band: Int, val dlMhz: Mhz)

    private class Row(val band: Int, val first: Int, val last: Int, val offsetMhz: Double)

    private val rows = listOf(
        Row(1, 10562, 10838, 0.0),
        Row(2, 9662, 9938, 0.0),
        Row(4, 1537, 1738, 1805.0),
        Row(5, 4357, 4458, 0.0),
        Row(8, 2937, 3088, 340.0),
    )

    fun lookup(uarfcn: Int): Result? {
        val r = rows.firstOrNull { uarfcn in it.first..it.last } ?: return null
        return Result(r.band, Mhz(r.offsetMhz + 0.2 * uarfcn))
    }
}

/** Cell-identity splits. */
object CellIds {
    data class Lte(val enb: Long, val sector: Int)
    data class Nr(val gnb: Long, val cell: Long)

    /** LTE: CI is 28 bits, eNB = CI >> 8, sector = CI & 0xFF. */
    fun lte(ci: Int): Lte {
        require(ci >= 0) { "CI must not be negative" }
        return Lte((ci ushr 8).toLong(), ci and 0xFF)
    }

    /** NR: NCI is 36 bits; gNB ID length is not signaled, default 24 bits (configurable, 22..32). */
    fun nr(nci: Long, gnbIdBits: Int = 24): Nr {
        require(gnbIdBits in 22..32) { "gNB ID length must be 22..32 bits" }
        require(nci in 0 until (1L shl 36)) { "NCI must fit in 36 bits" }
        val cellBits = 36 - gnbIdBits
        return Nr(nci ushr cellBits, nci and ((1L shl cellBits) - 1))
    }
}
