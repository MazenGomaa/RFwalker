package com.rfwalker.core.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiChannelsTest {
    @Test fun channels24() {
        assertEquals(1, WifiChannels.channelOf(2412))
        assertEquals(6, WifiChannels.channelOf(2437))
        assertEquals(13, WifiChannels.channelOf(2472))
        assertEquals(14, WifiChannels.channelOf(2484))
        assertNull(WifiChannels.channelOf(2413))
    }

    @Test fun channels5() {
        assertEquals(36, WifiChannels.channelOf(5180))
        assertEquals(100, WifiChannels.channelOf(5500))
        assertEquals(165, WifiChannels.channelOf(5825))
    }

    @Test fun channels6() {
        assertEquals(2, WifiChannels.channelOf(5935))
        assertEquals(1, WifiChannels.channelOf(5955))
        assertEquals(5, WifiChannels.channelOf(5975))
        assertEquals(233, WifiChannels.channelOf(7115))
        assertNull(WifiChannels.channelOf(5940))
    }

    @Test fun bands() {
        assertEquals(WifiBand.GHZ_2_4, WifiChannels.bandOf(2437))
        assertEquals(WifiBand.GHZ_5, WifiChannels.bandOf(5180))
        assertEquals(WifiBand.GHZ_6, WifiChannels.bandOf(5955))
        assertNull(WifiChannels.bandOf(900))
    }

    @Test fun freqOfInvertsChannelOf() {
        listOf(2412, 2484, 5180, 5500, 5935, 5955, 6415).forEach { f ->
            val band = WifiChannels.bandOf(f)!!
            assertEquals(f, WifiChannels.freqOf(band, WifiChannels.channelOf(f)!!))
        }
    }

    @Test fun dfsIs52To144On5GhzOnly() {
        assertFalse(WifiChannels.isDfs(5180)) // ch 36
        assertFalse(WifiChannels.isDfs(5240)) // ch 48
        assertTrue(WifiChannels.isDfs(5260)) // ch 52
        assertTrue(WifiChannels.isDfs(5720)) // ch 144
        assertFalse(WifiChannels.isDfs(5745)) // ch 149
        assertFalse(WifiChannels.isDfs(2437))
        assertFalse(WifiChannels.isDfs(5975)) // 6 GHz ch 5
    }

    @Test fun noCenterFreqAssumes20MhzAroundPrimary() {
        val s = WifiChannels.occupiedSpans(2437, WifiChannels.WIDTH_80, 0, 0).single()
        assertEquals(2427.0, s.lowMhz, 0.0)
        assertEquals(2447.0, s.highMhz, 0.0)
    }

    @Test fun width80UsesCenter() {
        val s = WifiChannels.occupiedSpans(5180, WifiChannels.WIDTH_80, 5210, 0).single()
        assertEquals(5170.0, s.lowMhz, 0.0)
        assertEquals(5250.0, s.highMhz, 0.0)
    }

    @Test fun width160() {
        val s = WifiChannels.occupiedSpans(5180, WifiChannels.WIDTH_160, 5250, 0).single()
        assertEquals(160.0, s.widthMhz, 0.0)
    }

    @Test fun width80Plus80GivesTwoSegments() {
        val s = WifiChannels.occupiedSpans(5180, WifiChannels.WIDTH_80_80, 5210, 5775)
        assertEquals(2, s.size)
        assertEquals(5735.0, s[1].lowMhz, 0.0)
        assertEquals(5815.0, s[1].highMhz, 0.0)
    }

    @Test fun overlap() {
        assertEquals(10.0, FreqSpan(2427.0, 2447.0).overlapMhz(FreqSpan(2437.0, 2457.0)), 0.0)
        assertEquals(0.0, FreqSpan(2402.0, 2422.0).overlapMhz(FreqSpan(2427.0, 2447.0)), 0.0)
    }

    @Test fun security() {
        val p = WifiSecurityParser::parse
        assertEquals(WifiSecurity.OPEN, p("[ESS]"))
        assertEquals(WifiSecurity.WEP, p("[WEP][ESS]"))
        assertEquals(WifiSecurity.WPA, p("[WPA-PSK-TKIP][ESS]"))
        assertEquals(WifiSecurity.WPA2, p("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"))
        assertEquals(WifiSecurity.WPA3, p("[RSN-SAE-CCMP][ESS]"))
        assertEquals(WifiSecurity.WPA2_WPA3, p("[RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals(WifiSecurity.ENTERPRISE, p("[WPA2-EAP/SHA1-CCMP][ESS]"))
        assertEquals(WifiSecurity.OWE, p("[RSN-OWE-CCMP][ESS]"))
        assertEquals(WifiSecurity.UNKNOWN, p(""))
    }
}
