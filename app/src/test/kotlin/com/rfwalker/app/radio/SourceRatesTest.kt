package com.rfwalker.app.radio

import com.rfwalker.core.source.RateSettings
import com.rfwalker.core.source.SourceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRatesTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val stored = MutableStateFlow(RateSettings(cellNormalMs = 6_000))
    private val rates = SourceRates(object : RateStore { override val rateSettings = stored }, scope)

    @After fun stop() = scope.cancel()

    @Test fun storedNormalRateIsUsed() {
        assertEquals(6_000L, rates.cellularMs())
    }

    @Test fun editAppliesFromTheNextRead() {
        stored.value = RateSettings(cellNormalMs = 9_000, linkLowMs = 7_000, lowPowerScans = true)
        assertEquals(9_000L, rates.cellularMs())
        rates.setLowPower(true)
        assertEquals(7_000L, rates.wifiLinkMs())
        assertTrue(rates.wifiScans())
    }

    @Test fun fasterWhileOpenUsesEditedNormal() {
        rates.setLowPower(true)
        rates.setFast(SourceId.CELLULAR, true)
        assertEquals(6_000L, rates.cellularMs())
    }
}
