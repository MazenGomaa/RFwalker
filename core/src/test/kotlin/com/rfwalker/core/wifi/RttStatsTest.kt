package com.rfwalker.core.wifi

import com.rfwalker.core.model.RttResult
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RttStatsTest {
    private fun ok(mm: Int, t: Long = 0) = RttResult("aa:bb:cc:dd:ee:01", RttResult.STATUS_SUCCESS, mm, 100, -50, 8, 7, t, 0)
    private fun fail(t: Long = 0) = RttResult("aa:bb:cc:dd:ee:01", RttResult.STATUS_FAIL, null, null, null, null, null, t, 0)

    @Test fun emptyHasNoValues() {
        val s = RttStats.summarize(emptyList())
        assertEquals(0, s.samples); assertEquals(0, s.successes); assertNull(s.medianMm); assertNull(s.spreadMm); assertNull(s.latest)
    }

    @Test fun failuresCountButAreNotAveraged() {
        val s = RttStats.summarize(listOf(ok(3000), fail(), ok(5000), fail(), ok(4000)))
        assertEquals(5, s.samples); assertEquals(3, s.successes); assertEquals(4000, s.medianMm)
    }

    @Test fun evenCountMedianIsMeanOfMiddleTwo() {
        assertEquals(2500, RttStats.summarize(listOf(ok(1000), ok(2000), ok(3000), ok(4000))).medianMm)
    }

    @Test fun spreadIsInterquartileRange() {
        // 1..9 m: p25 = 3 m, p75 = 7 m (linear interpolation) -> 4 m.
        val s = RttStats.summarize((1..9).map { ok(it * 1000) })
        assertEquals(4000, s.spreadMm)
    }

    @Test fun oneSuccessHasNoSpread() {
        val s = RttStats.summarize(listOf(ok(2000), fail()))
        assertEquals(2000, s.medianMm); assertNull(s.spreadMm)
    }

    @Test fun onlyTheLastWindowCounts() {
        val old = List(10) { ok(90_000, it.toLong()) }
        val recent = List(5) { ok(1000, 100L + it) }
        val s = RttStats.summarize(old + recent, window = 5)
        assertEquals(5, s.samples); assertEquals(1000, s.medianMm); assertEquals(104L, s.latest?.elapsedNs)
    }

    @Test fun negativeDistancesAreKeptRaw() {
        assertEquals(-200, RttStats.summarize(listOf(ok(-300), ok(-200), ok(-100))).medianMm)
    }

    private fun ap(bssid: String, rssi: Int, mc: Boolean = false, az: Boolean = false) =
        WifiApReading("x", bssid, Dbm(rssi), Mhz(5180.0), is80211mcResponder = mc, is80211azResponder = az)

    @Test fun targetsAreResponders_strongestFirst_capped() {
        val aps = listOf(ap("01", -70, mc = true), ap("02", -40), ap("03", -50, mc = true), ap("04", -60, az = true), ap("05", -80, mc = true))
        assertEquals(listOf("03", "04", "01"), RttStats.pickTargets(aps, maxPeers = 3))
    }

    @Test fun noRespondersNoTargets() {
        assertEquals(emptyList<String>(), RttStats.pickTargets(listOf(ap("01", -40)), maxPeers = 10))
    }

    @Test fun statusLabels() {
        assertEquals("ok", RttStats.statusLabel(0))
        assertEquals("failed", RttStats.statusLabel(1))
        assertEquals("AP does not answer 802.11mc", RttStats.statusLabel(2))
        assertEquals("status 9", RttStats.statusLabel(9))
    }

    @Test fun failureLabels() {
        assertEquals("failed", RttStats.failureLabel(1))
        assertEquals("Wi-Fi RTT is not available now", RttStats.failureLabel(2))
        assertEquals("code 7", RttStats.failureLabel(7))
    }

    @Test fun metres() {
        assertEquals("3.42 m", RttStats.metres(3420))
        assertEquals("-0.20 m", RttStats.metres(-200))
    }
}
