package com.rfwalker.core.wifi

import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

class CongestionTest {
    private fun ap(ssid: String, f: Int, rssi: Int, width: Int = 0, c0: Int = 0, c1: Int = 0) =
        WifiApReading(ssid, "aa:$ssid:$f", Dbm(rssi), Mhz(f.toDouble()), width, c0, c1)

    @Test fun candidates24AreOneSixEleven() {
        assertEquals(listOf(1, 6, 11), Congestion.candidates(WifiBand.GHZ_2_4, 40).map { it.channel })
    }

    @Test fun candidates5CountsAndDfs() {
        assertEquals(25, Congestion.candidates(WifiBand.GHZ_5, 20).size)
        assertEquals(12, Congestion.candidates(WifiBand.GHZ_5, 40).size)
        val c80 = Congestion.candidates(WifiBand.GHZ_5, 80)
        assertEquals(listOf(false, true, true, true, true, false), c80.map { it.dfs })
        assertEquals(2, Congestion.candidates(WifiBand.GHZ_5, 160).size)
    }

    @Test fun candidates6() {
        val c20 = Congestion.candidates(WifiBand.GHZ_6, 20)
        assertEquals(5, c20.first().channel)
        assertEquals(5975, c20.first().centerMhz)
        assertEquals(15, c20.size) // PSC 5, 21, ..., 229
        val c80 = Congestion.candidates(WifiBand.GHZ_6, 80)
        assertEquals(14, c80.size)
        assertEquals(5985, c80.first().centerMhz)
        assertEquals(7, c80.first().channel)
    }

    @Test fun singleApOnItsOwnChannel() {
        val s = Congestion.score(listOf(ap("a", 2437, -60)), Congestion.candidates(WifiBand.GHZ_2_4, 20))
        assertNull(s[0].interferenceDbm) // channel 1 span 2402-2422, AP 2427-2447
        assertEquals(-60.0, s[1].interferenceDbm!!, 1e-9)
        assertEquals(1, s[1].apCount)
        assertNull(s[2].interferenceDbm)
    }

    @Test fun partialOverlapScalesPower() {
        // AP on ch 3 (2422): span 2412-2432. Ch 1 span 2402-2422 shares 10 of 20 MHz -> half the power.
        val s = Congestion.score(listOf(ap("a", 2422, -60)), Congestion.candidates(WifiBand.GHZ_2_4, 20))
        assertEquals(-60.0 + 10 * log10(0.5), s[0].interferenceDbm!!, 1e-9)
        assertEquals(-60.0 + 10 * log10(0.25), s[1].interferenceDbm!!, 1e-9) // ch 6 span 2427-2447, shares 5 of 20
    }

    @Test fun twoEqualApsAddThreeDb() {
        val aps = listOf(ap("a", 2437, -60), ap("b", 2437, -60))
        val s = Congestion.score(aps, Congestion.candidates(WifiBand.GHZ_2_4, 20))[1]
        assertEquals(-60.0 + 10 * log10(2.0), s.interferenceDbm!!, 1e-9)
        assertEquals(2, s.apCount)
    }

    @Test fun mineSsidIsExcluded() {
        val aps = listOf(ap("home", 2437, -40), ap("other", 2437, -70))
        val s = Congestion.score(aps, Congestion.candidates(WifiBand.GHZ_2_4, 20), setOf("home"))[1]
        assertEquals(-70.0, s.interferenceDbm!!, 1e-9)
        assertEquals(1, s.apCount)
    }

    @Test fun wideApSpreadsPowerOverItsWidth() {
        // 80 MHz AP centered 5210 (5170-5250), -50 dBm. A 20 MHz candidate (ch 36, 5170-5190) gets a quarter.
        val a = ap("w", 5180, -50, WifiChannels.WIDTH_80, 5210)
        val s = Congestion.score(listOf(a), Congestion.candidates(WifiBand.GHZ_5, 20))
        assertEquals(-50.0 + 10 * log10(0.25), s.first { it.candidate.channel == 36 }.interferenceDbm!!, 1e-9)
        assertEquals(4, s.count { it.apCount == 1 })
    }

    @Test fun recommendationPicksEmptyThenQuietest() {
        val aps = listOf(ap("a", 2412, -50), ap("b", 2437, -70))
        val r = Congestion.recommend(aps, WifiBand.GHZ_2_4, 20)
        assertEquals(listOf(11, 6, 1), r.map { it.candidate.channel })
        assertNull(r[0].interferenceDbm)
    }

    @Test fun tieGoesToFewerAps() {
        // Both candidates see -60 dBm total: ch 1 from one AP, ch 11 from two APs at -63 dBm (-63 + 3.0103 = -59.99).
        val aps = listOf(ap("a", 2412, -60), ap("b", 2462, -63), ap("c", 2462, -63), ap("d", 2437, -40))
        val r = Congestion.recommend(aps.filter { it.ssid != "d" }, WifiBand.GHZ_2_4, 20)
        val order = r.map { it.candidate.channel }
        assertEquals(6, order[0]) // nothing seen
        assertEquals(1, order[1]) // tie at 0.1 dB, fewer APs
        assertEquals(11, order[2])
    }

    @Test fun otherBandsAreIgnored() {
        val r = Congestion.recommend(listOf(ap("a", 5180, -40)), WifiBand.GHZ_2_4, 20)
        assertTrue(r.all { it.interferenceDbm == null })
        assertFalse(r.isEmpty())
    }

    @Test fun emptyChannelsPreferNonDfs() {
        val r = Congestion.recommend(emptyList(), WifiBand.GHZ_5, 20)
        assertTrue(r.none { it.candidate.dfs })
        assertEquals(listOf(36, 40, 44), r.map { it.candidate.channel })
    }
}
