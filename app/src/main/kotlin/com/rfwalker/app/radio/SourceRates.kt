package com.rfwalker.app.radio

import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CoroutineScope
import com.rfwalker.app.di.AppScope
import com.rfwalker.core.source.RatePolicy
import com.rfwalker.core.source.RateSettings
import com.rfwalker.core.source.SourceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-wide source rates. A low-power recording slows the real and demo sources (the request rate itself drops, so it
 * saves power; the recorder never just drops rows). Screens read the same sources, so they slow down too, unless
 * **Faster while open** is on for that source. The sources read these values on every tick.
 */
/** Where the user's link rates are kept (Settings > Rates & sources; a fake in tests). */
interface RateStore {
    val rateSettings: Flow<RateSettings>
}

@Singleton
class SourceRates @Inject constructor(store: RateStore, @AppScope scope: CoroutineScope) {
    /** Latest stored rates; read on every tick, so an edit applies from the next tick. */
    private val rates: StateFlow<RateSettings> = store.rateSettings.stateIn(scope, SharingStarted.Eagerly, RateSettings())

    private val _lowPower = MutableStateFlow(false)
    val lowPower: StateFlow<Boolean> = _lowPower.asStateFlow()

    private val _fast = MutableStateFlow<Set<SourceId>>(emptySet())
    val fastWhileOpen: StateFlow<Set<SourceId>> = _fast.asStateFlow()

    /** Turning low-power off also clears every Faster-while-open choice. */
    fun setLowPower(on: Boolean) {
        _lowPower.value = on
        if (!on) _fast.value = emptySet()
    }

    fun setFast(id: SourceId, on: Boolean) = _fast.update { if (on) it + id else it - id }

    fun cellularMs(): Long = RatePolicy.cellularMs(rates.value, _lowPower.value, SourceId.CELLULAR in _fast.value)
    fun wifiLinkMs(): Long = RatePolicy.wifiLinkMs(rates.value, _lowPower.value, SourceId.WIFI in _fast.value)
    fun wifiScans(): Boolean = RatePolicy.wifiScans(rates.value, _lowPower.value, SourceId.WIFI in _fast.value)
}
