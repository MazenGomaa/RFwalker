package com.rfwalker.app.ui.screens

import com.rfwalker.core.model.RttResult
import com.rfwalker.core.model.P2pPeer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RttRowsTest {
    private fun last(r: RttResult) = rttRows(listOf(r)).first { it.first == "Last RTT" }.second!!
    private fun ok(az: Boolean?, mc: Boolean?) =
        RttResult("a", RttResult.STATUS_SUCCESS, 2500, 300, -55, 8, 8, 0, 0, is80211az = az, is80211mc = mc)

    @Test fun mcLabel_onlyFromItsOwnGetter() {
        assertFalse(last(ok(az = false, mc = null)).contains("11mc"))
        assertTrue(last(ok(az = false, mc = true)).contains("11mc"))
        assertTrue(last(ok(az = true, mc = null)).contains("11az"))
        assertFalse(last(ok(az = null, mc = false)).contains("11"))
    }

    private val extraLabels = listOf("Measured on", "AP location (LCI)", "AP address (LCR)")

    @Test fun rttRowsShowChannelAndLocation() {
        val full = ok(null, null).copy(freqMhz = 5180, bandwidthCode = 2, lciHex = "010008", lcrHex = "01000B")
        val rows = rttRows(listOf(full)).toMap()
        assertEquals(listOf("5180 MHz · 80 MHz wide", "010008", "01000B"), extraLabels.map { rows.getValue(it) })
        val absent = rttRows(listOf(ok(null, null))).toMap()
        assertEquals(listOf(null, null, null), extraLabels.map { absent.getValue(it) })
    }

    @Test fun gonePeerShowsGoneNotItsOldStatus() {
        val p = P2pPeer("a", "dev", null, null, 3, false, true, false, false, false)
        assertEquals("available", peerDetailRows(p, gone = false).toMap()["Status"])
        assertEquals("gone", peerDetailRows(p, gone = true).toMap()["Status"])
    }
}
