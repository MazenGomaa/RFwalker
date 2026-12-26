package com.rfwalker.core.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OuiTableTest {
    private val table = OuiTable.parse("E0D362\tTP-LINK TECHNOLOGIES CO.,LTD.\n001018\tBroadcom\n\nbad line\nZZZZZZ\tNope\n")

    @Test fun looksUpVendorByPrefix() {
        assertEquals(MacVendor.Known("TP-LINK TECHNOLOGIES CO.,LTD."), table.lookup("e0:d3:62:00:00:01"))
        assertEquals(MacVendor.Known("Broadcom"), table.lookup("00-10-18-AA-BB-CC"))
        assertEquals(2, table.size)
    }

    @Test fun locallyAdministeredIsRandomizedNotAVendor() {
        // 0x02 bit of the first octet set: randomized or virtual MAC (also how many mesh/guest SSIDs appear)
        assertEquals(MacVendor.Randomized, table.lookup("02:00:00:00:00:04"))
        assertEquals(MacVendor.Randomized, table.lookup("e2:d3:62:00:00:01"))
    }

    @Test fun unknownAndMalformed() {
        assertEquals(MacVendor.Unknown, table.lookup("ac:de:48:00:11:22"))
        assertNull(table.lookup("not a mac"))
        assertNull(table.lookup(""))
    }
}
