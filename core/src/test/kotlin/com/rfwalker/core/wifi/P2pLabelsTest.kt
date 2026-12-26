package com.rfwalker.core.wifi

import com.rfwalker.core.model.P2pPeer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class P2pLabelsTest {
    @Test fun wfaDeviceTypes() {
        assertEquals("Phone (dual-mode smartphone)", P2pLabels.deviceType("10-0050F204-5"))
        assertEquals("Display (TV)", P2pLabels.deviceType("7-0050F204-1"))
        assertEquals("Printer (printer)", P2pLabels.deviceType("3-0050F204-1"))
        assertEquals("Computer (notebook)", P2pLabels.deviceType("1-0050F204-5"))
        assertEquals("Multimedia (set-top box)", P2pLabels.deviceType("8-0050F204-4"))
    }

    @Test fun unknownSubcategory_keepsTheCategory() {
        assertEquals("Display (subtype 99)", P2pLabels.deviceType("7-0050F204-99"))
    }

    @Test fun vendorOui_isLabelledAsVendorSubtype() {
        assertEquals("Phone (vendor subtype)", P2pLabels.deviceType("10-00E04C01-3"))
    }

    @Test fun malformedOrMissing() {
        assertNull(P2pLabels.deviceType(null))
        assertNull(P2pLabels.deviceType(""))
        assertEquals("unknown (garbage)", P2pLabels.deviceType("garbage"))
        assertEquals("unknown (77-0050F204-1)", P2pLabels.deviceType("77-0050F204-1"))
        assertEquals("unknown (x-0050F204-1)", P2pLabels.deviceType("x-0050F204-1"))
    }

    @Test fun statusLabels() {
        assertEquals("connected", P2pLabels.status(0))
        assertEquals("invited", P2pLabels.status(1))
        assertEquals("failed", P2pLabels.status(2))
        assertEquals("available", P2pLabels.status(3))
        assertEquals("unavailable", P2pLabels.status(4))
        assertEquals("status 7", P2pLabels.status(7))
    }

    @Test fun wfdTypes() {
        assertEquals("source", P2pLabels.wfdDeviceType(0))
        assertEquals("primary sink", P2pLabels.wfdDeviceType(1))
        assertEquals("secondary sink", P2pLabels.wfdDeviceType(2))
        assertEquals("source or primary sink", P2pLabels.wfdDeviceType(3))
        assertEquals("type 9", P2pLabels.wfdDeviceType(9))
    }

    @Test fun wpsMethods() {
        assertEquals("push button · keypad · display", P2pLabels.wpsMethods(true, true, true))
        assertEquals("display", P2pLabels.wpsMethods(false, false, true))
        assertEquals("none", P2pLabels.wpsMethods(false, false, false))
    }

    private fun peer(mac: String, name: String = mac) =
        P2pPeer(mac, name, null, null, 3, false, true, false, false, false)

    @Test fun table_keepsFirstSeen_updatesLastSeen() {
        val t = P2pPeerTable()
        t.update(listOf(peer("a")), 100, 1)
        t.update(listOf(peer("a", "renamed"), peer("b")), 200, 2)
        val a = t.entries().first { it.peer.mac == "a" }
        assertEquals(100L, a.firstSeenNs); assertEquals(200L, a.lastSeenNs); assertEquals(2L, a.lastSeenWallMs)
        assertEquals("renamed", a.peer.name)
        assertEquals(2, t.entries().size)
    }

    @Test fun table_keepsPeersThatLeftTheList_withOldLastSeen() {
        val t = P2pPeerTable()
        t.update(listOf(peer("a"), peer("b")), 100, 1)
        t.update(listOf(peer("b")), 300, 3)
        val a = t.entries().first { it.peer.mac == "a" }
        assertEquals(100L, a.lastSeenNs)
        // Newest first.
        assertEquals("b", t.entries().first().peer.mac)
    }

    @Test fun peerMissingFromNewListIsGone() {
        val t = P2pPeerTable()
        t.update(listOf(peer("a"), peer("b")), 100, 1)
        assertEquals(listOf(false, false), t.entries().map { it.gone })
        t.update(listOf(peer("b")), 300, 3)
        assertEquals(mapOf("a" to true, "b" to false), t.entries().associate { it.peer.mac to it.gone })
    }

    @Test fun peerBackIsNotGone() {
        val t = P2pPeerTable()
        t.update(listOf(peer("a")), 100, 1)
        t.update(emptyList(), 200, 2)
        t.update(listOf(peer("a")), 300, 3)
        val a = t.entries().single()
        assertEquals(false, a.gone); assertEquals(100L, a.firstSeenNs); assertEquals(300L, a.lastSeenNs)
    }

    @Test fun table_clear() {
        val t = P2pPeerTable()
        t.update(listOf(peer("a")), 100, 1)
        t.clear()
        assertEquals(0, t.entries().size)
    }
}
