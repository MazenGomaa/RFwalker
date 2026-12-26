package com.rfwalker.core.ble

import org.junit.Assert.assertEquals
import org.junit.Test

class BleOrderTest {
    private fun dev(address: String, rssi: Double) =
        BleDevice(address, BleAddressKind.PUBLIC, null, rssi.toInt(), rssi, 0, 0, 1, 1.0, emptyList(), null, null, false)

    @Test fun starredFirstStable() {
        val list = listOf(dev("A0:00:00:00:00:01", -40.0), dev("A0:00:00:00:00:02", -50.0), dev("A0:00:00:00:00:03", -60.0), dev("A0:00:00:00:00:04", -70.0))
        val out = BleOrder.starredFirst(list, setOf("A0:00:00:00:00:04", "A0:00:00:00:00:02"))
        // Starred keep their relative order (by signal), then the others keep theirs.
        assertEquals(listOf("02", "04", "01", "03"), out.map { it.address.takeLast(2) })
    }

    @Test fun starredCaseInsensitive() {
        val list = listOf(dev("a0:00:00:00:00:01", -40.0), dev("a0:00:00:00:00:0b", -50.0))
        assertEquals("a0:00:00:00:00:0b", BleOrder.starredFirst(list, setOf("A0:00:00:00:00:0B")).first().address)
    }

    @Test fun starsEncodeRoundTrip() {
        val set = setOf(BleStars.encode("aa:bb:cc:dd:ee:01", "Tag", null), BleStars.encode("AA:BB:CC:DD:EE:02", null, null))
        assertEquals(mapOf("AA:BB:CC:DD:EE:01" to "Tag", "AA:BB:CC:DD:EE:02" to null), BleStars.decode(set))
    }

    @Test fun starsRemoveByAddressAnyName() {
        val set = setOf(BleStars.encode("AA:BB:CC:DD:EE:01", "Old name", null), BleStars.encode("AA:BB:CC:DD:EE:02", null, null))
        assertEquals(setOf(BleStars.encode("AA:BB:CC:DD:EE:02", null, null)), BleStars.without(set, "aa:bb:cc:dd:ee:01"))
    }

    @Test fun noStarsKeepsOrder() {
        val list = listOf(dev("A0:00:00:00:00:01", -40.0), dev("A0:00:00:00:00:02", -50.0))
        assertEquals(list, BleOrder.starredFirst(list, emptySet()))
    }
}
