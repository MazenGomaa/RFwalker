package com.rfwalker.app.settings

import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ThresholdHolderTest {
    private class FakeStore(initial: String?) : ThresholdStore {
        override val thresholdsJson = MutableStateFlow(initial)
        override suspend fun setThresholdsJson(json: String) { thresholdsJson.value = json }
    }

    @Test fun garbageStoredGivesDefaults() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val h = ThresholdHolder(FakeStore("{not json"), scope)
        assertEquals(ThresholdSet.DEFAULTS, h.thresholds.value)
        scope.cancel()
    }

    @Test fun setEmitsAndStores() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val store = FakeStore(null)
        val h = ThresholdHolder(store, scope)
        val edited = ThresholdSet.DEFAULTS.with(ThresholdKey.WIFI_RSSI, Thresholds(-55.0, -67.0, -80.0))
        h.set(edited)
        assertEquals(edited, withTimeout(2_000) { h.thresholds.first { it == edited } })
        assertEquals(edited, ThresholdSet.parse(store.thresholdsJson.value))
        scope.cancel()
    }

    @Test fun storedEditIsReadAtStart() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val h = ThresholdHolder(FakeStore("""{"GNSS_CN0":[40,30,20]}"""), scope)
        assertEquals(Thresholds(40.0, 30.0, 20.0), h.thresholds.value[ThresholdKey.GNSS_CN0])
        scope.cancel()
    }
}
