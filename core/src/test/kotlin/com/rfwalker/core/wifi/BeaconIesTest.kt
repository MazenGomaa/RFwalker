package com.rfwalker.core.wifi

import com.rfwalker.core.model.RawIe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeaconIesTest {
    private fun ie(id: Int, vararg b: Int, ext: Int = 0) = RawIe(id, ext, ByteArray(b.size) { b[it].toByte() })
    private fun ext(extId: Int, vararg b: Int) = ie(255, *b, ext = extId)
    private fun parse(vararg ies: RawIe) = BeaconIes.parse(ies.toList())

    @Test fun emptyGivesAllNull() {
        val b = parse()
        assertNull(b.countryCode)
        assertNull(b.txPowerDbm)
        assertNull(b.spatialStreams)
        assertNull(b.fastRoaming11r)
        assertNull(b.wps)
        assertTrue(b.vendorOuis.isEmpty())
    }

    @Test fun country() {
        val b = parse(ie(7, 'E'.code, 'G'.code, 'I'.code, 1, 13, 20))
        assertEquals("EG", b.countryCode)
        assertEquals("indoor", b.countryEnvironment)
        assertEquals("any", parse(ie(7, 'D'.code, 'E'.code, 0x20)).countryEnvironment)
        assertNull(parse(ie(7, 'D'.code)).countryCode) // too short
    }

    @Test fun tpcReportAndPowerConstraint() {
        val b = parse(ie(35, 0x14, 0xFE), ie(32, 3))
        assertEquals(20, b.txPowerDbm)
        // Link margin is reserved (0) in beacons and probe responses: not parsed, so never shown as a measurement.
        assertEquals(null, BeaconInfo::class.java.declaredFields.firstOrNull { it.name == "linkMarginDb" })
        assertEquals(3, b.powerConstraintDb)
        assertNull(parse(ie(35, 0x14)).txPowerDbm) // wrong length
    }

    @Test fun htStreams() {
        // cap info (2), A-MPDU (1), MCS set (16): rx bitmask 0xFF 0xFF 0 0 -> 2 streams
        val ht = IntArray(26).also { it[3] = 0xFF; it[4] = 0xFF }
        assertEquals(2, parse(ie(45, *ht)).htStreams)
        assertNull(parse(ie(45, 1, 2, 3)).htStreams)
    }

    @Test fun vhtStreams() {
        // cap info (4), rx MCS map LE: streams 1-3 = MCS 0-9 (2), 4-8 not supported (3)
        // bits: ss1=2, ss2=2, ss3=2, ss4..8=3 -> 0b11_11_11_11_11_10_10_10 = 0xFFEA
        val vht = intArrayOf(0, 0, 0, 0, 0xEA, 0xFF, 0, 0, 0, 0, 0, 0)
        assertEquals(3, parse(ie(191, *vht)).vhtStreams)
    }

    @Test fun heStreamsAndWifi7() {
        // MAC cap (6) + PHY cap (11) + rx map <=80 LE: ss1,ss2 supported (0), rest 3 -> 0b11_11_11_11_11_11_00_00 = 0xFFF0
        val he = IntArray(21).also { it[17] = 0xF0; it[18] = 0xFF }
        val b = parse(ext(35, *he), ext(108, 0, 0))
        assertEquals(2, b.heStreams)
        assertTrue(b.eht)
        assertEquals(2, b.spatialStreams) // best of HE / VHT / HT
        assertFalse(parse(ext(35, *he)).eht)
    }

    @Test fun roamingFlags() {
        val ext127 = IntArray(9).also { it[2] = 1 shl 3; it[3] = 1 shl 7; it[8] = 1 shl 6 } // bits 19, 31, 70
        val b = parse(ie(54, 0x12, 0x34, 0x01), ie(70, 0x02, 0, 0, 0, 0), ie(127, *ext127))
        assertEquals(true, b.fastRoaming11r)
        assertEquals(true, b.neighborReport11k)
        assertEquals(true, b.bssTransition11v)
        assertEquals(true, b.interworking)
        assertEquals(true, b.ftmResponder)
        val none = parse(ie(70, 0, 0, 0, 0, 0), ie(127, 0, 0, 0))
        assertEquals(false, none.neighborReport11k)
        assertEquals(false, none.bssTransition11v)
        assertNull(none.ftmResponder) // extended capabilities too short to hold bit 70
        assertNull(none.fastRoaming11r) // no Mobility Domain element: unknown, not "no"
    }

    @Test fun wpsFields() {
        fun tlv(type: Int, s: String) = intArrayOf(type shr 8, type and 0xFF, 0, s.length) + s.map { it.code }
        val body = intArrayOf(0x00, 0x50, 0xF2, 0x04) + tlv(0x1021, "TP-Link") + tlv(0x1023, "Archer") +
            tlv(0x1024, "C6") + tlv(0x1011, "Home") + tlv(0x1042, "1234")
        val w = parse(ie(221, *body)).wps!!
        assertEquals("TP-Link", w.manufacturer)
        assertEquals("Archer", w.modelName)
        assertEquals("C6", w.modelNumber)
        assertEquals("Home", w.deviceName)
        assertEquals("1234", w.serialNumber)
    }

    @Test fun truncatedWpsTlvIsIgnored() {
        val body = intArrayOf(0x00, 0x50, 0xF2, 0x04, 0x10, 0x21, 0x00, 0x20, 'T'.code) // claims 32 bytes, has 1
        assertNull(parse(ie(221, *body)).wps?.manufacturer)
    }

    @Test fun vendorOuisAndChipHint() {
        val b = parse(ie(221, 0x00, 0x10, 0x18, 0x02, 0x00), ie(221, 0x00, 0x50, 0xF2, 0x02, 0x01))
        assertEquals(listOf("00:10:18", "00:50:F2"), b.vendorOuis)
        assertEquals("Broadcom", b.chipVendorHint)
    }

    @Test fun multiLinkMldMac() {
        // control (2, type 0 basic), common info length, MLD MAC
        val b = parse(ext(107, 0x00, 0x00, 0x07, 0xAA, 0xBB, 0xCC, 0x01, 0x02, 0x03))
        assertEquals("aa:bb:cc:01:02:03", b.mldMac)
        assertNull(parse(ext(107, 0x00, 0x00, 0x07, 0xAA)).mldMac)
    }

    @Test fun garbageNeverThrows() {
        val junk = (0..255).map { id -> ie(id, 0xFF) } + (0..255).map { e -> ext(e, 0xFF) }
        BeaconIes.parse(junk) // must not throw
    }

    @Test fun maxPhyRate() {
        assertEquals(1201.0, PhyRate.maxMbps(standardCode = 6, widthMhz = 80, streams = 2)!!, 0.5)
        assertEquals(300.0, PhyRate.maxMbps(4, 40, 2)!!, 0.5)
        assertEquals(866.7, PhyRate.maxMbps(5, 80, 2)!!, 0.5)
        assertEquals(54.0, PhyRate.maxMbps(1, 20, 1)!!, 0.01)
        assertNull(PhyRate.maxMbps(6, 80, null))
        assertNull(PhyRate.maxMbps(0, 80, 2))
    }
}
