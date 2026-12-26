package com.rfwalker.core.wifi

import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WifiStatsTest {
    private val WT = ThresholdSet.DEFAULTS[ThresholdKey.WIFI_RSSI]
    private fun ap(
        ssid: String?, bssid: String, rssi: Int, freq: Int,
        widthCode: Int = 0, c0: Int = 0, c1: Int = 0, caps: String = "",
    ) = WifiApReading(ssid, bssid, Dbm(rssi), Mhz(freq.toDouble()), widthCode, c0, c1, capabilities = caps)

    @Test fun emptyInputGivesZerosAndAllChannelsFree() {
        val s = WifiStats.summarize(emptyList(), null, WT)
        assertEquals(0, s.apCount)
        assertEquals(0, s.networkCount)
        assertEquals(0, s.hiddenCount)
        assertEquals(13, s.occupancy[WifiBand.GHZ_2_4]!!.free)
        assertEquals(0, s.occupancy[WifiBand.GHZ_2_4]!!.occupied)
        assertEquals(25, s.occupancy[WifiBand.GHZ_5]!!.free)
        assertNull(s.yourNetwork)
        assertNull(s.reportedClients)
        assertEquals(0, s.mcResponders)
    }

    @Test fun channels20() {
        assertEquals((1..13).toList(), WifiStats.channels20(WifiBand.GHZ_2_4))
        val c5 = WifiStats.channels20(WifiBand.GHZ_5)
        assertEquals(25, c5.size)
        assertEquals(36, c5.first())
        assertEquals(165, c5.last())
        val c6 = WifiStats.channels20(WifiBand.GHZ_6)
        assertEquals(59, c6.size)
        assertEquals(1, c6.first())
        assertEquals(233, c6.last())
    }

    @Test fun hiddenCountedAsApNotNetwork() {
        val s = WifiStats.summarize(
            listOf(ap("Home", "a", -60, 2412), ap("Home", "b", -60, 2437), ap(null, "c", -60, 2462), ap("", "d", -60, 5180)),
            null,
            WT,
        )
        assertEquals(4, s.apCount)
        assertEquals(1, s.networkCount)
        assertEquals(2, s.hiddenCount)
        assertEquals(mapOf("Home" to 2), s.multiApSsids)
        assertEquals(3, s.apsPerBand[WifiBand.GHZ_2_4])
        assertEquals(1, s.apsPerBand[WifiBand.GHZ_5])
    }

    @Test fun nulByteSsidIsHidden() {
        // Many hidden APs send N zero bytes instead of an empty SSID.
        val s = WifiStats.summarize(
            listOf(ap("\u0000\u0000\u0000", "a", -60, 2412), ap("\u0000\u0000\u0000", "b", -60, 2437), ap("Home", "c", -60, 2462)),
            null,
            WT,
        )
        assertEquals(3, s.apCount)
        assertEquals(1, s.networkCount)
        assertEquals(2, s.hiddenCount)
        assertEquals(emptyMap<String, Int>(), s.multiApSsids)
    }

    @Test fun oneSixtyMhzOccupiesEightChannels() {
        val s = WifiStats.summarize(listOf(ap("A", "a", -55, 5180, widthCode = 3, c0 = 5250)), null, WT)
        val occ = s.occupancy[WifiBand.GHZ_5]!!
        assertEquals(listOf(36, 40, 44, 48, 52, 56, 60, 64), occ.channels.filter { it.overlappingAps > 0 }.map { it.channel })
    }

    @Test fun twentyMhzOnChannel6Occupies3To9() {
        val s = WifiStats.summarize(listOf(ap("A", "a", -50, 2437)), null, WT)
        val occ = s.occupancy[WifiBand.GHZ_2_4]!!
        assertEquals(7, occ.occupied)
        assertEquals(6, occ.free)
        occ.channels.forEach { row ->
            assertEquals("primary ch ${row.channel}", if (row.channel == 6) 1 else 0, row.primaryAps)
            assertEquals("overlap ch ${row.channel}", if (row.channel in 3..9) 1 else 0, row.overlappingAps)
        }
        assertEquals(-50, occ.channels.first { it.channel == 6 }.strongestDbm)
        assertNull(occ.channels.first { it.channel == 1 }.strongestDbm)
        assertNull(occ.channels.first { it.channel == 1 }.interferenceDbm)
    }

    @Test fun eightyMhzOccupiesFourFiveGhzChannels() {
        val s = WifiStats.summarize(listOf(ap("A", "a", -55, 5180, widthCode = 2, c0 = 5210)), null, WT)
        val occ = s.occupancy[WifiBand.GHZ_5]!!
        assertEquals(4, occ.occupied)
        assertEquals(listOf(36, 40, 44, 48), occ.channels.filter { it.overlappingAps > 0 }.map { it.channel })
        assertEquals(listOf(36), occ.channels.filter { it.primaryAps > 0 }.map { it.channel })
    }

    @Test fun eightyPlusEightyOccupiesBothSegments() {
        // primary 36, segment 1 centred on 42 (36-48), segment 2 centred on 155 (149-161)
        val s = WifiStats.summarize(listOf(ap("A", "a", -55, 5180, widthCode = 4, c0 = 5210, c1 = 5775)), null, WT)
        val occ = s.occupancy[WifiBand.GHZ_5]!!
        assertEquals(listOf(36, 40, 44, 48, 149, 153, 157, 161), occ.channels.filter { it.overlappingAps > 0 }.map { it.channel })
    }

    @Test fun signalBuckets() {
        val s = WifiStats.summarize(
            listOf(-45, -50, -60, -70, -85).mapIndexed { i, r -> ap("N$i", "b$i", r, 2412) },
            null,
            WT,
        )
        assertEquals(2, s.signal[Quality.EXCELLENT])
        assertEquals(1, s.signal[Quality.GOOD])
        assertEquals(1, s.signal[Quality.FAIR])
        assertEquals(1, s.signal[Quality.POOR])
    }

    @Test fun signalUsesThresholds() {
        val aps = listOf(ap("N", "b", -60, 2412))
        assertEquals(1, WifiStats.summarize(aps, null, WT).signal[Quality.GOOD])
        assertEquals(1, WifiStats.summarize(aps, null, Thresholds(-60.0, -67.0, -80.0)).signal[Quality.EXCELLENT])
    }

    @Test fun mixes() {
        val s = WifiStats.summarize(
            listOf(
                ap("A", "a", -60, 2412, caps = "[WPA2-PSK-CCMP][ESS]"),
                ap("B", "b", -60, 2437, caps = "[WPA2-PSK-CCMP][ESS]"),
                ap("C", "c", -60, 2462, caps = "[ESS]"),
            ),
            null,
            WT,
        )
        assertEquals(mapOf(WifiSecurity.WPA2 to 2, WifiSecurity.OPEN to 1), s.security)
        assertEquals(mapOf(20 to 3), s.widthsMhz)
        assertEquals(mapOf("—" to 3), s.standards)
    }

    @Test fun yourNetworkUsesLinkFreqWhenApNotInScan() {
        val link = WifiLinkReading("Mine", "x", Dbm(-40), Mhz(2437.0))
        val s = WifiStats.summarize(listOf(ap("A", "a", -70, 2437), ap("B", "b", -62, 2442)), link, WT)
        assertEquals(LinkNeighbours(WifiBand.GHZ_2_4, 6, coChannelAps = 1, overlappingAps = 2, strongestOtherDbm = -62), s.yourNetwork)
    }

    @Test fun yourNetworkExcludesTheLinkApItself() {
        val link = WifiLinkReading("Mine", "x", Dbm(-40), Mhz(5180.0))
        val s = WifiStats.summarize(
            listOf(ap("Mine", "x", -40, 5180, widthCode = 1, c0 = 5190), ap("B", "b", -75, 5200)),
            link,
            WT,
        )
        // link AP is 40 MHz (5170-5210), so B on ch 40 overlaps but does not share the primary
        assertEquals(LinkNeighbours(WifiBand.GHZ_5, 36, coChannelAps = 0, overlappingAps = 1, strongestOtherDbm = -75), s.yourNetwork)
    }

    @Test fun yourNetworkNullWithoutLinkFreq() {
        val link = WifiLinkReading("Mine", "x", Dbm(-40), null)
        assertNull(WifiStats.summarize(listOf(ap("A", "a", -70, 2437)), link, WT).yourNetwork)
    }
}
