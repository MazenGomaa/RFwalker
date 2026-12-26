package com.rfwalker.core.units

import org.junit.Assert.assertEquals
import org.junit.Test

class UnitsTest {
    @Test fun valuesKeepTheirUnitInToString() {
        assertEquals("-95 dBm", Dbm(-95).toString())
        assertEquals("1800.0 MHz", Mhz(1800.0).toString())
    }

    @Test(expected = IllegalArgumentException::class) fun dbRejectsNaN() { Db(Double.NaN) }
    @Test(expected = IllegalArgumentException::class) fun mhzRejectsZero() { Mhz(0.0) }
    @Test(expected = IllegalArgumentException::class) fun mhzRejectsInfinity() { Mhz(Double.POSITIVE_INFINITY) }
    @Test(expected = IllegalArgumentException::class) fun dbHzRejectsNegative() { DbHz(-1.0) }
}
