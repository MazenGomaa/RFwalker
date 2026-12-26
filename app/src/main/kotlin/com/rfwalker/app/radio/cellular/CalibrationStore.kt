package com.rfwalker.app.radio.cellular

import com.rfwalker.core.cellular.PairedReading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** Paired service-menu readings per SIM slot, kept in memory for comparing the app with `*#0011#`. */
@Singleton
class CalibrationStore @Inject constructor() {
    private val _pairs = MutableStateFlow<Map<Int, List<PairedReading>>>(emptyMap())
    val pairs: StateFlow<Map<Int, List<PairedReading>>> = _pairs.asStateFlow()

    fun add(slot: Int, reading: PairedReading) = _pairs.update { it + (slot to (it[slot].orEmpty() + reading)) }
    fun clear(slot: Int) = _pairs.update { it - slot }
}
