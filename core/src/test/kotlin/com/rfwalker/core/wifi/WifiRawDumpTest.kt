package com.rfwalker.core.wifi

import com.rfwalker.core.model.RawIe
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiRawDumpTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun printsEveryIeAsHexAndTheParsedValues() {
        val ap = WifiApReading(
            "Home", "aa:bb:cc:00:00:01", Dbm(-50), Mhz(2412.0),
            ies = listOf(RawIe(7, 0, bytes('E'.code, 'G'.code, 'I'.code)), RawIe(255, 35, bytes(0x01, 0xFF))),
            securityTypes = listOf(2, 4), apMldMac = "aa:bb:cc:00:00:10", apMloLinkId = 1, affiliatedMloLinks = 2,
        )
        val out = WifiRawDump.format(0, 0, null, listOf(ap), demo = false)
        assertTrue(out, "ie 7 len 3: 45 47 49" in out)
        assertTrue(out, "ie 255/35 len 2: 01 FF" in out)
        assertTrue(out, "country=EG (indoor)" in out)
        assertTrue(out, "securityTypes=[2, 4] (WPA2-Personal (PSK), WPA3-Personal (SAE))" in out)
        assertTrue(out, "mld=aa:bb:cc:00:00:10 link=1 affiliated=2" in out)
    }

    @Test fun noIesSaysSo() {
        val out = WifiRawDump.format(0, 0, null, listOf(WifiApReading("A", "b", Dbm(-50), Mhz(2412.0))), demo = false)
        assertTrue(out, "ies=none" in out)
        assertTrue(out, "securityTypes=-" in out)
    }
}
