package com.rfwalker.core.cellular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelMathTest {
    private val eps = 1e-6

    private fun lte(earfcn: Int) = requireNotNull(Earfcn.lookup(earfcn)) { "EARFCN $earfcn not found" }

    // ---- EARFCN ----
    @Test fun earfcnReferenceValues() {
        // earfcn, band, dl MHz, ul MHz
        val cases = listOf(
            listOf(0.0, 1.0, 2110.0, 1920.0),
            listOf(100.0, 1.0, 2120.0, 1930.0),
            listOf(1300.0, 3.0, 1815.0, 1720.0),
            listOf(1575.0, 3.0, 1842.5, 1747.5),
            listOf(3050.0, 7.0, 2650.0, 2530.0),
            listOf(3748.0, 8.0, 954.8, 909.8),
            listOf(6300.0, 20.0, 806.0, 847.0),
            listOf(9210.0, 28.0, 758.0, 703.0),
        )
        for (c in cases) {
            val r = lte(c[0].toInt())
            assertEquals(c[1].toInt(), r.band)
            assertEquals(c[2], r.dlMhz.value, eps)
            assertEquals(c[3], r.ulMhz!!.value, eps)
        }
    }

    @Test fun earfcnTddSharesDlAndUl() {
        val b40 = lte(38750) // 2300 + 0.1 * 100
        assertEquals(40, b40.band)
        assertTrue(b40.isTdd)
        assertEquals(2310.0, b40.dlMhz.value, eps)
        assertEquals(2310.0, b40.ulMhz!!.value, eps)
        val b41 = lte(40620) // 2496 + 0.1 * 970
        assertEquals(41, b41.band)
        assertEquals(2593.0, b41.dlMhz.value, eps)
    }

    @Test fun earfcnDlOnlyBandsHaveNoUl() {
        assertNull(lte(9660).ulMhz) // band 29
        assertNull(lte(67336).ulMhz) // band 67
    }

    @Test fun earfcnFirstAndLastChannelOfEveryBandMapToThatBand() {
        for (band in Earfcn.bands) {
            val range = requireNotNull(Earfcn.dlRange(band))
            assertEquals("first of band $band", band, lte(range.first).band)
            assertEquals("last of band $band", band, lte(range.last).band)
        }
    }

    @Test fun earfcnChannelsOutsideAnyBandAreNull() {
        for (n in listOf(-1, 4950, 5009, 5380, 10360, 35999, 60255, 65535, 70646)) assertNull("earfcn $n", Earfcn.lookup(n))
    }

    @Test fun earfcnRangesNeverOverlap() {
        val ranges = Earfcn.bands.map { requireNotNull(Earfcn.dlRange(it)) }.sortedBy { it.first }
        for (i in 1 until ranges.size) assertTrue(ranges[i].first > ranges[i - 1].last)
    }

    @Test fun earfcnBandEdgeFrequencies() {
        assertEquals(1805.0, lte(1200).dlMhz.value, eps)
        assertEquals(1879.9, lte(1949).dlMhz.value, eps)
        assertEquals(791.0, lte(6150).dlMhz.value, eps)
        assertEquals(820.9, lte(6449).dlMhz.value, eps)
        assertEquals(2620.0, lte(2750).dlMhz.value, eps)
        assertEquals(2689.9, lte(3449).dlMhz.value, eps)
        assertEquals(2169.9, lte(599).dlMhz.value, eps)
        assertEquals(1920.0, lte(0).ulMhz!!.value, eps)
        assertEquals(1979.9, lte(599).ulMhz!!.value, eps)
    }

    @Test fun earfcnCoversEveryBandInTheSpecTable() {
        val expected = (1..14) + listOf(17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32) +
            (33..53) + (65..76) + listOf(85, 87, 88)
        assertEquals(expected, Earfcn.bands)
    }

    // ---- NR-ARFCN ----
    @Test fun nrArfcnReferenceValues() {
        assertEquals(0.5, NrArfcn.frequencyMhz(100)!!.value, eps)
        assertEquals(3489.42, NrArfcn.frequencyMhz(632628)!!.value, eps) // common n78 channel
        assertEquals(3000.0, NrArfcn.frequencyMhz(600000)!!.value, eps)
        assertEquals(24250.08, NrArfcn.frequencyMhz(2016667)!!.value, eps)
        assertEquals(2140.0, NrArfcn.frequencyMhz(428000)!!.value, eps) // n1
        assertEquals(3600.0, NrArfcn.frequencyMhz(640000)!!.value, eps)
    }

    @Test fun nrArfcnRasterBoundaries() {
        assertEquals(2999.995, NrArfcn.frequencyMhz(599999)!!.value, eps)
        assertEquals(3000.015, NrArfcn.frequencyMhz(600001)!!.value, eps)
        assertEquals(3000.0 + 0.015 * 1_416_666, NrArfcn.frequencyMhz(2016666)!!.value, eps)
        assertEquals(24250.08 + 0.06 * (3279165 - 2016667), NrArfcn.frequencyMhz(3279165)!!.value, 1e-5)
        assertNull(NrArfcn.frequencyMhz(3279166))
        assertNull(NrArfcn.frequencyMhz(-1))
        assertNull(NrArfcn.frequencyMhz(0)) // 0 Hz is not a valid Mhz
    }

    @Test fun nrArfcnRoundTrip() {
        for (n in listOf(1, 100, 599999, 600000, 632628, 2016666, 2016667, 3279165)) {
            assertEquals(n, NrArfcn.fromFrequencyMhz(NrArfcn.frequencyMhz(n)!!.value))
        }
    }

    @Test fun nrBandCandidates() {
        assertEquals(listOf(77, 78), NrArfcn.bandCandidates(632628)) // 3489.42 MHz
        assertEquals(listOf(77), NrArfcn.bandCandidates(NrArfcn.fromFrequencyMhz(3900.0)!!))
        assertEquals(listOf(1), NrArfcn.bandCandidates(428000)) // 2140 MHz
        assertEquals(listOf(3), NrArfcn.bandCandidates(NrArfcn.fromFrequencyMhz(1842.5)!!))
        assertEquals(listOf(79), NrArfcn.bandCandidates(NrArfcn.fromFrequencyMhz(4700.0)!!))
        assertEquals(emptyList<Int>(), NrArfcn.bandCandidates(2016667))
    }

    // ---- GSM ----
    @Test fun gsmReferenceValues() {
        val p = GsmArfcn.candidates(1).single()
        assertEquals(GsmArfcn.Band.GSM900, p.band)
        assertEquals(890.2, p.ulMhz.value, eps)
        assertEquals(935.2, p.dlMhz.value, eps)
        val e = GsmArfcn.candidates(975).single()
        assertEquals(GsmArfcn.Band.EGSM900, e.band)
        assertEquals(880.2, e.ulMhz.value, eps)
        assertEquals(925.2, e.dlMhz.value, eps)
        val g850 = GsmArfcn.candidates(128).single()
        assertEquals(GsmArfcn.Band.GSM850, g850.band)
        assertEquals(824.2, g850.ulMhz.value, eps)
        assertEquals(869.2, g850.dlMhz.value, eps)
        val dcs = GsmArfcn.candidates(885).single()
        assertEquals(GsmArfcn.Band.DCS1800, dcs.band)
        assertEquals(1784.8, dcs.ulMhz.value, eps)
        assertEquals(1879.8, dcs.dlMhz.value, eps)
    }

    @Test fun gsmBandEdges() {
        assertEquals(890.0, GsmArfcn.candidates(0).single().ulMhz.value, eps)
        assertEquals(914.8, GsmArfcn.candidates(124).single().ulMhz.value, eps)
        assertEquals(889.8, GsmArfcn.candidates(1023).single().ulMhz.value, eps)
        assertEquals(848.8, GsmArfcn.candidates(251).single().ulMhz.value, eps)
        for (n in listOf(-1, 125, 127, 252, 511, 886, 974, 1024)) assertTrue("arfcn $n", GsmArfcn.candidates(n).isEmpty())
    }

    @Test fun gsmChannels512To810AreAmbiguousBetweenDcsAndPcs() {
        for (n in listOf(512, 600, 810)) {
            assertEquals(setOf(GsmArfcn.Band.DCS1800, GsmArfcn.Band.PCS1900), GsmArfcn.candidates(n).map { it.band }.toSet())
        }
        val both = GsmArfcn.candidates(512)
        assertEquals(1930.2, both.first { it.band == GsmArfcn.Band.PCS1900 }.dlMhz.value, eps)
        assertEquals(1805.2, both.first { it.band == GsmArfcn.Band.DCS1800 }.dlMhz.value, eps)
        assertEquals(1, GsmArfcn.candidates(811).size)
    }

    // ---- UMTS ----
    @Test fun uarfcnReferenceValuesAndEdges() {
        val cases = listOf(
            Triple(10562, 1, 2112.4), Triple(10838, 1, 2167.6), Triple(10700, 1, 2140.0),
            Triple(9662, 2, 1932.4), Triple(9938, 2, 1987.6),
            Triple(1537, 4, 2112.4), Triple(1738, 4, 2152.6),
            Triple(4357, 5, 871.4), Triple(4458, 5, 891.6),
            Triple(2937, 8, 927.4), Triple(3088, 8, 957.6),
        )
        for ((n, band, dl) in cases) {
            val r = requireNotNull(Uarfcn.lookup(n)) { "UARFCN $n" }
            assertEquals(band, r.band)
            assertEquals(dl, r.dlMhz.value, eps)
        }
        for (n in listOf(10561, 10839, 3089, 2936, 0, -5)) assertNull("uarfcn $n", Uarfcn.lookup(n))
    }

    // ---- Cell IDs ----
    @Test fun lteCellId() {
        val c = CellIds.lte(0x1234567)
        assertEquals(0x12345L, c.enb)
        assertEquals(0x67, c.sector)
        assertEquals(CellIds.Lte(0, 0), CellIds.lte(0))
        assertEquals(CellIds.Lte(0xFFFFFL, 0xFF), CellIds.lte(0x0FFFFFFF))
    }

    @Test(expected = IllegalArgumentException::class) fun lteRejectsNegativeCi() { CellIds.lte(-1) }

    @Test fun nrCellId() {
        val nci = (0xABCDEFL shl 12) or 0x123L
        assertEquals(CellIds.Nr(0xABCDEFL, 0x123L), CellIds.nr(nci))
        val g22 = CellIds.nr(nci, 22)
        assertEquals(nci ushr 14, g22.gnb)
        assertEquals(nci and 0x3FFF, g22.cell)
        assertEquals(CellIds.Nr(0xFFFFFFFFL, 0xF), CellIds.nr((1L shl 36) - 1, 32))
    }

    @Test(expected = IllegalArgumentException::class) fun nrRejectsBadLength() { CellIds.nr(1, 40) }
    @Test(expected = IllegalArgumentException::class) fun nrRejectsOversizedNci() { CellIds.nr(1L shl 36) }
}
