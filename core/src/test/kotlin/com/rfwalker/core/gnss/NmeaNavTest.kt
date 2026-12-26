package com.rfwalker.core.gnss

import com.rfwalker.core.model.NavMessageReading
import com.rfwalker.core.model.NmeaSentence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NmeaNavTest {
    private fun withSum(body: String) = "$" + body + "*" + String.format("%02X", body.fold(0) { a, c -> a xor c.code })

    // ---- NMEA ----

    @Test fun parsesTheClassicGgaWithItsChecksum() {
        val p = Nmea.parse("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47\r\n")!!
        assertEquals("GP", p.talker)
        assertEquals("GGA", p.type)
        assertEquals(NmeaChecksum.OK, p.checksum)
        assertEquals("1", p.fields[5])
    }

    @Test fun badMissingAndProprietary() {
        assertEquals(NmeaChecksum.BAD, Nmea.parse("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*48")!!.checksum)
        assertEquals(NmeaChecksum.MISSING, Nmea.parse("\$GNRMC,1,2,3")!!.checksum)
        val q = Nmea.parse(withSum("PQGSV,1,1,0"))!!
        assertEquals("P", q.talker)
        assertEquals("QGSV", q.type)
        assertNull(Nmea.parse("hello"))
        assertNull(Nmea.parse(""))
    }

    @Test fun gsaGivesFixModeAndDops() {
        val gsa = Nmea.parse(withSum("GNGSA,A,3,05,07,13,,,,,,,,,,1.6,0.9,1.3,1"))!!
        val fix = Nmea.updateFix(NmeaFixInfo(), gsa, elapsedNs = 10)
        assertEquals(3, fix.gsaMode)
        assertEquals(1.6, fix.pdop!!, 1e-9)
        assertEquals(0.9, fix.hdop!!, 1e-9)
        assertEquals(1.3, fix.vdop!!, 1e-9)
        assertEquals("3D", fix.fixTypeLabel(nowNs = 10))
        assertNull(fix.fixTypeLabel(nowNs = 10 + NmeaFixInfo.FRESH_NS + 1))
        assertEquals("2D", Nmea.updateFix(NmeaFixInfo(), Nmea.parse(withSum("GPGSA,A,2,,,,,,,,,,,,,9.9,9.9,"))!!, 0).fixTypeLabel(0))
        assertEquals("No fix", Nmea.fixModeLabel(1))
        assertNull(NmeaFixInfo().fixTypeLabel(0))
    }

    @Test fun badChecksumDoesNotChangeTheFixAndGgaQualityIsRead() {
        val bad = Nmea.parse("\$GNGSA,A,2,,,,,,,,,,,,,1,1,1*00")!!
        assertNull(Nmea.updateFix(NmeaFixInfo(), bad, 0).gsaMode)
        val gga = Nmea.updateFix(NmeaFixInfo(), Nmea.parse("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47")!!, 5)
        assertEquals(1, gga.ggaQuality)
        assertEquals(8, gga.ggaSatellites)
        assertEquals("RTK float", Nmea.ggaQualityLabel(5))
    }

    @Test fun positionIsMaskedInPositionSentencesOnly() {
        assertEquals(
            "\$GPGGA,123519,hidden,hidden,hidden,hidden,1,08,0.9,545.4,M,46.9,M,,*47",
            Nmea.maskPosition("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47"),
        )
        assertEquals("\$GNRMC,1,A,hidden,hidden,hidden,hidden,0.1", Nmea.maskPosition("\$GNRMC,1,A,3003.0,N,03114.1,E,0.1"))
        assertEquals("\$GNGLL,hidden,hidden,hidden,hidden,1,A", Nmea.maskPosition("\$GNGLL,3003.0,N,03114.1,E,1,A"))
        // An empty position (no fix) stays empty.
        assertEquals("\$GNGGA,1,,,,,0,00", Nmea.maskPosition("\$GNGGA,1,,,,,0,00"))
        val gsv = withSum("GPGSV,3,1,11,03,03,111,00")
        assertEquals(gsv, Nmea.maskPosition(gsv))
    }

    /** S24 dump 2026-11-05: sentences arrive with CR/LF; unmasked ones printed a blank line after them. */
    @Test fun maskedOutputHasNoLineEnd() {
        val gsv = withSum("GPGSV,3,1,11,03,03,111,00")
        assertEquals(gsv, Nmea.maskPosition("$gsv\r\n"))
        assertEquals("\$GNGLL,hidden,hidden,hidden,hidden,1,A", Nmea.maskPosition("\$GNGLL,3003.0,N,03114.1,E,1,A\r\n"))
        assertEquals("not nmea", Nmea.maskPosition("not nmea\r\n"))
    }

    @Test fun logKeepsTheNewestAndCountsPerKey() {
        val log = NmeaLog(capacity = 2)
        listOf(withSum("GPGSV,1,1,0"), withSum("GPGSV,1,1,0"), withSum("GNGSA,A,3,,,,,,,,,,,,,1,1,1"), "junk").forEachIndexed { i, t ->
            log.add(NmeaSentence(i.toLong(), 0, 0, t))
        }
        assertEquals(4L, log.total)
        assertEquals(2, log.recent().size)
        assertEquals(mapOf("(unparsed)" to 1L, "GNGSA" to 1L, "GPGSV" to 2L), log.counts())
        assertEquals(3, log.fix.gsaMode)
    }

    @Test fun messagesDumpNeverContainsThePosition() {
        val gga = "\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47"
        val text = GnssRawRows.messagesDump(
            listOf(NmeaSentence(1, 0, 0, gga)), mapOf("GPGGA" to 1L), 1, NmeaFixInfo(), 0,
            emptyList(), emptyMap(), 0, "running=false",
        )
        assertFalse(text.contains("4807.038"))
        assertFalse(text.contains("01131.000"))
        assertTrue(text.contains("GPGGA=1"))
    }

    // ---- navigation messages ----

    private fun nav(type: Int, words: List<Int>, status: Int = 1) = NavMessageReading(
        0, 0, type, 5, 1, 3, status,
        ByteArray(words.size * 4) { i -> (words[i / 4] ushr (24 - 8 * (i % 4))).toByte() },
    )

    @Test fun gpsHowGivesSubframeAndTow() {
        val tlm = 0x8B shl 22
        val how = (12345 shl 13) or (3 shl 8)
        val h = GpsLnav.header(nav(NavMessageLabels.TYPE_GPS_L1CA, listOf(tlm, how) + List(8) { 0 }))!!
        assertTrue(h.preambleOk)
        assertEquals(3, h.subframeId)
        assertEquals(12345 * 6, h.towSeconds)
    }

    @Test fun howIsInvertedWhenTheTlmEndsInOne() {
        val tlm = (0x8B shl 22) or 1
        val how = (777 shl 13) or (5 shl 8)
        val sent = (how xor (0xFFFFFF shl 6)) and 0x3FFFFFFF
        val h = GpsLnav.header(nav(NavMessageLabels.TYPE_GPS_L1CA, listOf(tlm, sent) + List(8) { 0 }))!!
        assertEquals(5, h.subframeId)
        assertEquals(777 * 6, h.towSeconds)
    }

    @Test fun otherTypesAndShortDataAreNotDecoded() {
        assertNull(GpsLnav.header(nav(NavMessageLabels.TYPE_GAL_I, listOf(0, 0))))
        assertNull(GpsLnav.header(nav(NavMessageLabels.TYPE_GPS_L1CA, listOf(0x8B shl 22))))
        assertFalse(GpsLnav.header(nav(NavMessageLabels.TYPE_GPS_L1CA, listOf(0, 0)))!!.preambleOk)
    }

    @Test fun labelsHexAndLog() {
        assertEquals("Galileo I/NAV", NavMessageLabels.type(0x0601))
        assertEquals("type 0x999", NavMessageLabels.type(0x999))
        assertEquals("parity rebuilt", NavMessageLabels.status(2))
        assertEquals("00FF8B", NavMessageLabels.hex(byteArrayOf(0, -1, 0x8B.toByte())))
        val log = NavMessageLog(capacity = 1)
        log.add(nav(0x0101, listOf(0), status = 1)); log.add(nav(0x0601, listOf(0), status = 0))
        assertEquals(2L, log.total)
        assertEquals(1L, log.unverified)
        assertEquals(1, log.recent().size)
        assertEquals(mapOf(0x0101 to 1L, 0x0601 to 1L), log.counts())
    }
}
