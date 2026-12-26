package com.rfwalker.core.wifi

import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BssLoadTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun parsesStationCountAndUtilisation() {
        val l = BssLoadParser.parse(bytes(0x03, 0x00, 0x33, 0x00, 0x00))
        assertEquals(BssLoad(3, 51), l)
        assertEquals(20, l!!.utilizationPct)
    }

    @Test fun stationCountIsLittleEndianUnsigned() {
        val l = BssLoadParser.parse(bytes(0x2C, 0x01, 0xFF, 0, 0))
        assertEquals(BssLoad(300, 255), l)
        assertEquals(100, l!!.utilizationPct)
        assertEquals(BssLoad(65535, 0), BssLoadParser.parse(bytes(0xFF, 0xFF, 0, 0, 0)))
    }

    @Test fun wrongLengthIsIgnored() {
        assertNull(BssLoadParser.parse(bytes(1, 0, 2, 0)))
        assertNull(BssLoadParser.parse(bytes(1, 0, 2, 0, 0, 0)))
        assertNull(BssLoadParser.parse(ByteArray(0)))
    }

    private fun ap(bssid: String, freq: Int, sta: Int?, util: Int?) = WifiApReading(
        "N$bssid", bssid, Dbm(-60), Mhz(freq.toDouble()), bssLoadStationCount = sta, bssLoadUtilizationRaw = util,
    )

    @Test fun bssLoadMeanPerPrimaryChannel() {
        val s = WifiStats.summarize(listOf(ap("a", 5180, 3, 51), ap("b", 5180, 4, 102), ap("c", 5200, null, null)), null, ThresholdSet.DEFAULTS[ThresholdKey.WIFI_RSSI])
        val rows = s.occupancy[WifiBand.GHZ_5]!!.channels
        val ch36 = rows.first { it.channel == 36 }
        assertEquals(30, ch36.meanUtilizationPct)
        assertEquals(2, ch36.utilizationReporters)
        val ch40 = rows.first { it.channel == 40 }
        assertNull(ch40.meanUtilizationPct)
        assertEquals(0, ch40.utilizationReporters)
        assertEquals(7, s.reportedClients)
    }

    @Test fun rawDumpShowsBssLoad() {
        val withLoad = WifiRawDump.format(0, 0, null, listOf(ap("a", 5180, 3, 51)), demo = false)
        assertTrue(withLoad, "bssLoad=3 sta, 51/255" in withLoad)
        val without = WifiRawDump.format(0, 0, null, listOf(ap("b", 5180, null, null)), demo = false)
        assertTrue(without, "bssLoad=-" in without)
    }
}
