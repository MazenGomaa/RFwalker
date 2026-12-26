package com.rfwalker.core.wifi

import com.rfwalker.core.model.IfaceCounters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrafficRateTest {
    private fun c(rx: Long?, tx: Long?, iface: String = "wlan0") = IfaceCounters(iface, rx, tx)
    private val s = 1_000_000_000L

    @Test fun firstSampleHasNoRate() {
        assertNull(TrafficRate.between(null, 0, c(100, 100), s))
    }

    @Test fun bytesPerSecondFromDeltas() {
        val r = TrafficRate.between(c(1_000, 500), 0, c(3_000, 1_500), 2 * s)!!
        assertEquals(1_000.0, r.rxBytesPerSec!!, 1e-9)
        assertEquals(500.0, r.txBytesPerSec!!, 1e-9)
    }

    @Test fun counterResetOrNegativeDeltaGivesNoValue() {
        val r = TrafficRate.between(c(5_000, 5_000), 0, c(100, 6_000), s)!!
        assertNull(r.rxBytesPerSec)
        assertEquals(1_000.0, r.txBytesPerSec!!, 1e-9)
    }

    @Test fun interfaceChangeGivesNoRate() {
        assertNull(TrafficRate.between(c(1, 1, "wlan0"), 0, c(9, 9, "wlan1"), s))
    }

    @Test fun unsupportedCountersGiveNoValue() {
        val r = TrafficRate.between(c(null, 10), 0, c(null, 20), s)!!
        assertNull(r.rxBytesPerSec)
        assertEquals(10.0, r.txBytesPerSec!!, 1e-9)
    }

    @Test fun zeroOrNegativeTimeGivesNoRate() {
        assertNull(TrafficRate.between(c(1, 1), s, c(2, 2), s))
    }

    @Test fun formatting() {
        assertEquals("0 B/s", TrafficRate.format(0.0))
        assertEquals("950 B/s", TrafficRate.format(950.0))
        assertEquals("1.2 kB/s", TrafficRate.format(1_234.0))
        assertEquals("3.4 MB/s", TrafficRate.format(3_400_000.0))
        assertEquals("—", TrafficRate.format(null))
    }
}
