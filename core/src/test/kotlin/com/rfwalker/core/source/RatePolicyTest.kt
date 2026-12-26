package com.rfwalker.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RatePolicyTest {
    private val r = RateSettings()

    @Test fun normalRates() {
        assertEquals(2_000L, RatePolicy.cellularMs(r, lowPower = false, fast = false))
        assertEquals(1_000L, RatePolicy.wifiLinkMs(r, lowPower = false, fast = false))
        assertTrue(RatePolicy.wifiScans(r, lowPower = false, fast = false))
    }

    @Test fun lowPowerRates() {
        assertEquals(5_000L, RatePolicy.cellularMs(r, lowPower = true, fast = false))
        assertEquals(5_000L, RatePolicy.wifiLinkMs(r, lowPower = true, fast = false))
        assertFalse(RatePolicy.wifiScans(r, lowPower = true, fast = false))
    }

    @Test fun lowPowerButFasterWhileOpenIsNormal() {
        assertEquals(2_000L, RatePolicy.cellularMs(r, lowPower = true, fast = true))
        assertEquals(1_000L, RatePolicy.wifiLinkMs(r, lowPower = true, fast = true))
        assertTrue(RatePolicy.wifiScans(r, lowPower = true, fast = true))
    }

    @Test fun fastWithoutLowPowerChangesNothing() {
        assertEquals(2_000L, RatePolicy.cellularMs(r, lowPower = false, fast = true))
    }

    @Test fun editedNormalUsedByFasterWhileOpen() {
        val e = RateSettings(cellNormalMs = 4_000, linkNormalMs = 3_000)
        assertEquals(4_000L, RatePolicy.cellularMs(e, lowPower = true, fast = true))
        assertEquals(3_000L, RatePolicy.wifiLinkMs(e, lowPower = true, fast = true))
        assertEquals(4_000L, RatePolicy.cellularMs(e, lowPower = false, fast = false))
    }

    @Test fun editedLowUsedInLowPower() {
        val e = RateSettings(cellLowMs = 10_000, linkLowMs = 8_000)
        assertEquals(10_000L, RatePolicy.cellularMs(e, lowPower = true, fast = false))
        assertEquals(8_000L, RatePolicy.wifiLinkMs(e, lowPower = true, fast = false))
    }

    @Test fun lowPowerScansSwitch() {
        val on = RateSettings(lowPowerScans = true)
        assertTrue(RatePolicy.wifiScans(on, lowPower = true, fast = false))
        assertTrue(RatePolicy.wifiScans(on, lowPower = false, fast = false))
        assertFalse(RatePolicy.wifiScans(r, lowPower = true, fast = false))
    }

    @Test fun coercedClampsFloorsAndMax() {
        val c = RateSettings(cellNormalMs = 1_000, cellLowMs = 90_000, linkNormalMs = 500, linkLowMs = 2_400).coerced()
        assertEquals(2_000L, c.cellNormalMs)
        assertEquals(60_000L, c.cellLowMs)
        assertEquals(1_000L, c.linkNormalMs)
        assertEquals(2_000L, c.linkLowMs)
        assertEquals(2_000L, RateSettings(cellNormalMs = 2_400).coerced().cellNormalMs)
    }

    @Test fun jsonRoundTrip() {
        val e = RateSettings(cellNormalMs = 6_000, cellLowMs = 12_000, linkNormalMs = 2_000, linkLowMs = 9_000, lowPowerScans = true)
        assertEquals(e, RateSettings.parse(e.toJson()))
    }

    @Test fun parseGarbageGivesDefaults() {
        listOf(null, "", "{", "[]", """{"cellNormalMs":"x"}""").forEach { assertEquals(it.toString(), r, RateSettings.parse(it)) }
    }

    @Test fun parseCoercesAndKeepsOtherFields() {
        val p = RateSettings.parse("""{"cellNormalMs":500,"linkLowMs":7000}""")
        assertEquals(RateSettings(cellNormalMs = 2_000, linkLowMs = 7_000), p)
    }
}
