package com.rfwalker.core.wifi

import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WifiAggregatorTest {
    private val s = 1_000_000_000L
    private fun ap(b: String, rssi: Int, stampUs: Long? = null) =
        WifiApReading("n", b, Dbm(rssi), Mhz(2437.0), scanTimestampUs = stampUs)

    @Test fun historyGrowsAndIsTrimmedToFiveMinutes() {
        val a = WifiAggregator()
        for (i in 0..70) a.onScan(i * 5 * s, listOf(ap("a", -50 - i)))
        val h = a.entries(350 * s).single().history
        assertEquals(300 * s, h.last().elapsedNs - h.first().elapsedNs)
        assertEquals(61, h.size)
    }

    @Test fun duplicateScanTimestampAddsNoPoint() {
        val a = WifiAggregator()
        a.onScan(0, listOf(ap("a", -50, 1000)))
        a.onScan(2 * s, listOf(ap("a", -50, 1000)))
        a.onScan(4 * s, listOf(ap("a", -52, 2000)))
        assertEquals(2, a.entries(4 * s).single().history.size)
    }

    @Test fun missingApStaysGreyedThenDrops() {
        val a = WifiAggregator()
        a.onScan(0, listOf(ap("a", -50), ap("b", -60)))
        a.onScan(10 * s, listOf(ap("a", -50)))
        val e = a.entries(25 * s).associateBy { it.latest.bssid }
        assertNull(e.getValue("a").missingForSec)
        assertEquals(25, e.getValue("b").missingForSec)
        assertEquals(1, a.entries(61 * s).size)
    }

    @Test fun presentApHasNoMissingMark() {
        val a = WifiAggregator()
        a.onScan(0, listOf(ap("a", -50)))
        assertNull(a.entries(30 * s).single().missingForSec)
    }

    @Test fun roamNeedsSameSsidAndNewBssid() {
        fun l(ssid: String?, bssid: String?) = WifiLinkReading(ssid, bssid, Dbm(-55), Mhz(5180.0))
        assertEquals("b2", WifiRoam.detect(l("x", "b1"), l("x", "b2"))!!.toBssid)
        assertNull(WifiRoam.detect(l("x", "b1"), l("x", "b1")))
        assertNull(WifiRoam.detect(l("x", "b1"), l("y", "b2")))
        assertNull(WifiRoam.detect(null, l("x", "b2")))
        assertNull(WifiRoam.detect(l("x", "b1"), null))
        assertNull(WifiRoam.detect(l(null, "b1"), l(null, "b2")))
        assertNull(WifiRoam.detect(l("x", null), l("x", "b2")))
    }
}
