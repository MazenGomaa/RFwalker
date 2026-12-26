package com.rfwalker.core.track

import com.rfwalker.core.ble.BeepRate
import com.rfwalker.core.gnss.GnssBand
import com.rfwalker.core.model.Rat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val S = 1_000_000_000L

class TrackSeriesTest {
    @Test fun firstValueIsItsOwnSmoothedValue() {
        val s = TrackSeries()
        s.add(1 * S, -80.0)
        assertEquals(TrackSample(1 * S, -80.0, -80.0), s.latest)
    }

    @Test fun emaWithAlphaPointThree() {
        val s = TrackSeries()
        s.add(1 * S, -80.0)
        s.add(2 * S, -70.0)
        assertEquals(-77.0, s.latest!!.smoothed, 1e-9)
        assertEquals(-70.0, s.latest!!.raw, 1e-9)
    }

    @Test fun sameMeasurementTimeIgnored() {
        val s = TrackSeries()
        s.add(1 * S, -80.0)
        s.add(1 * S, -60.0)
        assertEquals(1, s.samples(1 * S).size)
        assertEquals(-80.0, s.latest!!.smoothed, 1e-9)
    }

    @Test fun historyTrimsAtTwoMinutes() {
        val s = TrackSeries()
        for (i in 0..200) s.add(i * S, -70.0)
        val kept = s.samples(200 * S)
        assertTrue(kept.all { it.tNs >= 80 * S })
        assertEquals(80 * S, kept.first().tNs)
        assertEquals(200 * S, kept.last().tNs)
    }

    @Test fun clearEmpties() {
        val s = TrackSeries()
        s.add(1 * S, -80.0)
        s.clear()
        assertNull(s.latest)
        assertTrue(s.samples(1 * S).isEmpty())
        s.add(2 * S, -60.0)
        assertEquals(-60.0, s.latest!!.smoothed, 1e-9)
    }

    @Test fun setAlphaRecomputesFromRaw() {
        val s = TrackSeries(TrackMode.SMOOTH.alpha)
        s.add(1 * S, -80.0)
        s.add(2 * S, -70.0)
        assertEquals(-77.0, s.latest!!.smoothed, 1e-9)
        s.setAlpha(TrackMode.FAST.alpha)
        val kept = s.samples(2 * S)
        assertEquals(listOf(1 * S, 2 * S), kept.map { it.tNs })
        assertEquals(listOf(-80.0, -70.0), kept.map { it.raw })
        assertEquals(-80.0, kept[0].smoothed, 1e-9)
        assertEquals(-73.0, kept[1].smoothed, 1e-9)
    }

    @Test fun modeChangeOnEmptySeries() {
        val s = TrackSeries()
        s.setAlpha(0.7)
        assertNull(s.latest)
        s.add(1 * S, -60.0)
        assertEquals(-60.0, s.latest!!.smoothed, 1e-9)
    }
}

class TrackBeepTest {
    private val gnss = TrackTarget.GnssSat(1, 5, GnssBand.L1)
    private val ble = TrackTarget.Ble("AA:BB:CC:DD:EE:FF")

    @Test fun gnssEnds() {
        assertEquals(100L, TrackBeep.intervalMs(gnss, 50.0))
        assertEquals(1500L, TrackBeep.intervalMs(gnss, 15.0))
        assertEquals(1500L, TrackBeep.intervalMs(gnss, 5.0))
    }

    @Test fun bleEqualsBeepRate() {
        // TrackRange BLE is −100..−30, BeepRate is −100..−40: the plan says BLE beeps equal BeepRate, so BLE uses it.
        listOf(-100.0, -70.0, -40.0).forEach { assertEquals(BeepRate.intervalMs(it), TrackBeep.intervalMs(ble, it)) }
    }

    @Test fun ranges() {
        assertEquals(-100.0..-30.0, TrackRange.of(ble))
        assertEquals(-100.0..-30.0, TrackRange.of(TrackTarget.WifiAp("aa:bb:cc:dd:ee:ff")))
        assertEquals(-125.0..-60.0, TrackRange.of(TrackTarget.Cell(1, Rat.LTE, 1, 1, null)))
        assertEquals(15.0..50.0, TrackRange.of(gnss))
    }
}
