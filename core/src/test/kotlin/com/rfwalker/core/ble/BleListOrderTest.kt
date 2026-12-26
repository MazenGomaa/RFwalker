package com.rfwalker.core.ble

import org.junit.Assert.assertEquals
import org.junit.Test

/** Build 24: the Devices list shows new values every second but moves its rows only every 5 s, and never while in use. */
class BleListOrderTest {
    private val order = BleListOrder()

    private fun dev(id: String, rssi: Double) =
        BleDevice(id, BleAddressKind.PUBLIC, null, rssi.toInt(), rssi, 0, 0, 1, 1.0, emptyList(), null, null, false)

    /** Devices as the aggregator gives them: strongest first. */
    private fun list(vararg d: Pair<String, Double>) = d.map { dev(it.first, it.second) }.sortedByDescending { it.smoothedRssiDbm }

    private fun at(seconds: Double, devices: List<BleDevice>, starred: Set<String> = emptySet(), frozen: Boolean = false) =
        order.apply(devices, starred, (seconds * 1e9).toLong(), frozen)

    private fun ids(devices: List<BleDevice>) = devices.map { it.address }

    @Test fun firstCallSorts() {
        assertEquals(listOf("C", "A", "B"), ids(at(100.0, list("A" to -50.0, "B" to -60.0, "C" to -70.0), starred = setOf("C"))))
    }

    @Test fun orderHeldUntilFiveSeconds() {
        at(100.0, list("A" to -50.0, "B" to -60.0))
        val swapped = list("A" to -70.0, "B" to -60.0)
        assertEquals(listOf("A", "B"), ids(at(104.9, swapped)))
        assertEquals(listOf("B", "A"), ids(at(105.0, swapped)))
    }

    @Test fun valuesUpdateWhileHeld() {
        at(100.0, list("A" to -50.0, "B" to -60.0))
        val out = at(101.0, list("A" to -70.0, "B" to -55.0))
        assertEquals(listOf("A" to -70.0, "B" to -55.0), out.map { it.address to it.smoothedRssiDbm })
    }

    @Test fun newDeviceGoesLastUntilResort() {
        at(100.0, list("A" to -50.0, "B" to -60.0))
        val withNew = list("A" to -50.0, "B" to -60.0, "N" to -30.0)
        assertEquals(listOf("A", "B", "N"), ids(at(101.0, withNew)))
        assertEquals(listOf("N", "A", "B"), ids(at(105.0, withNew)))
    }

    @Test fun newDevicesKeepTheirPlacesWhileHeld() {
        at(100.0, list("A" to -50.0))
        at(101.0, list("A" to -50.0, "N" to -80.0))
        assertEquals(listOf("A", "N", "M"), ids(at(102.0, list("A" to -50.0, "N" to -80.0, "M" to -40.0))))
    }

    @Test fun frozenHoldsPastFiveSeconds() {
        at(100.0, list("A" to -50.0, "B" to -60.0))
        assertEquals(listOf("A", "B"), ids(at(130.0, list("A" to -70.0, "B" to -60.0), frozen = true)))
    }

    @Test fun resortsOnFirstCallAfterUnfreeze() {
        at(100.0, list("A" to -50.0, "B" to -60.0))
        val swapped = list("A" to -70.0, "B" to -60.0)
        at(109.0, swapped, frozen = true)
        assertEquals(listOf("B", "A"), ids(at(110.0, swapped)))
    }

    @Test fun goneDeviceDropsOutWhileFrozen() {
        at(100.0, list("A" to -50.0, "B" to -60.0, "C" to -70.0))
        assertEquals(listOf("A", "C"), ids(at(101.0, list("A" to -75.0, "C" to -70.0), frozen = true)))
    }

    @Test fun starredFirstAfterResort() {
        val devices = list("A" to -50.0, "B" to -60.0)
        at(100.0, devices)
        assertEquals(listOf("A", "B"), ids(at(101.0, devices, starred = setOf("B"))))
        assertEquals(listOf("B", "A"), ids(at(105.0, devices, starred = setOf("B"))))
    }
}
