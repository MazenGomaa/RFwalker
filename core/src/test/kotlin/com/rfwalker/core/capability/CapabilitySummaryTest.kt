package com.rfwalker.core.capability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilitySummaryTest {
    @Test fun bluetoothOffCountsOnlyBluetoothOffUnknowns() {
        val off = Decision(null, "not checked: Bluetooth was off", emptyList())
        val other = Decision(null, "not checked: no answer", emptyList())
        val d = mapOf(
            Feature.BLE_2M_PHY to off, Feature.BLE_CODED_PHY to off, Feature.BLE_LE_AUDIO to other,
            Feature.WIFI_RTT to Decision(true, "x", emptyList()),
        )
        assertEquals(2, CapabilitySummary.bluetoothOffCount(d))
        assertEquals(0, CapabilitySummary.bluetoothOffCount(null))
    }

    private fun all(supported: Boolean?, reason: String = "x") =
        Feature.entries.associateWith { Decision(supported, reason, emptyList()) }

    private fun area(list: List<AreaSummary>, a: Area) = list.single { it.area == a }

    @Test fun pendingBeforeAreaDone() {
        val s = CapabilitySummary.of(all(true), setOf(Area.CELLULAR))
        val wifi = area(s, Area.WIFI)
        assertTrue(wifi.segments.all { it == SegmentState.PENDING })
        assertEquals("checking…", wifi.countText)
        assertEquals(SegmentState.HAS, area(s, Area.CELLULAR).segments.first())
    }

    @Test fun nullDecisionsAllPending() {
        val s = CapabilitySummary.of(null, Area.entries.toSet())
        assertEquals(Area.entries.toList(), s.map { it.area })
        assertTrue(s.all { a -> a.segments.all { it == SegmentState.PENDING } && a.countText == "checking…" })
    }

    @Test fun segmentsInCatalogOrder() {
        val d = all(true) + (Feature.WIFI_RTT to Decision(false, "x", emptyList()))
        val wifi = area(CapabilitySummary.of(d, Area.entries.toSet()), Area.WIFI)
        assertEquals(6, wifi.total)
        assertEquals(SegmentState.MISSING, wifi.segments[3])
        assertEquals(5, wifi.has)
        assertEquals("5 of 6", wifi.countText)
    }

    @Test fun everythingText() =
        assertEquals("everything", area(CapabilitySummary.of(all(true), Area.entries.toSet()), Area.CELLULAR).countText)

    @Test fun bluetoothOffText() {
        val off = Decision(null, "not checked: Bluetooth was off", emptyList())
        val d = all(true) + listOf(
            Feature.BLE_EXTENDED_SCAN, Feature.BLE_2M_PHY, Feature.BLE_CODED_PHY, Feature.BLE_LE_AUDIO,
        ).associateWith { off }
        val bt = area(CapabilitySummary.of(d, Area.entries.toSet()), Area.BLUETOOTH)
        assertEquals(7, bt.total)
        assertEquals(4, bt.unknown)
        assertEquals("3 of 7, 4 need Bluetooth on", bt.countText)
        assertEquals(SegmentState.UNKNOWN, bt.segments[2])
    }

    @Test fun otherUnknownText() {
        val d = all(true) + (Feature.WIFI_RTT to Decision(null, "not checked: PackageManager FEATURE_WIFI_RTT failed (boom)", emptyList()))
        assertEquals("5 of 6, 1 can't tell yet", area(CapabilitySummary.of(d, Area.entries.toSet()), Area.WIFI).countText)
    }
}
