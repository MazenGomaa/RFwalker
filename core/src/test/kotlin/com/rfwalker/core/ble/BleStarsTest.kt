package com.rfwalker.core.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BleStarsTest {
    @Test fun threeFieldRoundTrip() {
        val s = BleStars.encode("aa:bb:cc:dd:ee:ff", "Buds", BleAddressKind.RESOLVABLE)
        assertEquals(listOf(StarredBle("AA:BB:CC:DD:EE:FF", "Buds", BleAddressKind.RESOLVABLE)), BleStars.decodeAll(setOf(s)))
        // The old address -> name map still gives the bare name, not the kind.
        assertEquals(mapOf("AA:BB:CC:DD:EE:FF" to "Buds"), BleStars.decode(setOf(s)))
    }

    @Test fun twoFieldOldFormatHasNoKind() {
        assertEquals(listOf(StarredBle("AA:BB:CC:DD:EE:FF", "Buds", null)), BleStars.decodeAll(setOf("AA:BB:CC:DD:EE:FF\u0001Buds")))
    }

    @Test fun bareAddressOldFormat() {
        assertEquals(listOf(StarredBle("AA:BB:CC:DD:EE:FF", null, null)), BleStars.decodeAll(setOf("aa:bb:cc:dd:ee:ff")))
    }

    @Test fun unknownKindNameIsNull() {
        val d = BleStars.decodeAll(setOf("AA:BB:CC:DD:EE:FF\u0001x\u0001BOGUS")).single()
        assertEquals("x", d.name)
        assertNull(d.kind)
    }

    @Test fun nullNameAndKindRoundTrip() {
        assertEquals(StarredBle("AA:BB:CC:DD:EE:FF", null, null), BleStars.decodeAll(setOf(BleStars.encode("AA:BB:CC:DD:EE:FF", null, null))).single())
    }

    @Test fun sortedByNameThenAddress() {
        val stored = setOf(
            BleStars.encode("00:00:00:00:00:03", "Zed", null),
            BleStars.encode("00:00:00:00:00:02", "Amp", null),
            BleStars.encode("00:00:00:00:00:01", "Amp", null),
        )
        assertEquals(listOf("01", "02", "03"), BleStars.decodeAll(stored).map { it.address.takeLast(2) })
    }

    @Test fun withoutRemovesAnyFormat() {
        val addr = "AA:BB:CC:DD:EE:FF"
        val stored = setOf("aa:bb:cc:dd:ee:ff", "$addr\u0001Buds", BleStars.encode(addr, "Buds", BleAddressKind.PUBLIC), "11:22:33:44:55:66")
        assertEquals(setOf("11:22:33:44:55:66"), BleStars.without(stored, addr))
    }
}
