package com.rfwalker.app.radio.cellular

import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.core.cellular.MetricValue
import com.rfwalker.core.cellular.Metrics
import com.rfwalker.core.cellular.TimedSeries
import com.rfwalker.core.cellular.headline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Last two minutes of the primary metric per SIM, for the sparklines. It only listens to the cellular source
 * (it never starts it), so it fills while a screen or recording holds the source, and survives tab switches.
 */
@Singleton
class CellularHistory @Inject constructor(registry: SourceRegistry, @AppScope scope: CoroutineScope) {
    private val series = HashMap<Int, TimedSeries>()
    private val _points = MutableStateFlow<Map<Int, List<TimedSeries.Point>>>(emptyMap())
    val points: StateFlow<Map<Int, List<TimedSeries.Point>>> = _points.asStateFlow()

    init {
        scope.launch {
            registry.cellular.readings.collect { batch ->
                for (sim in batch.items) {
                    val metric: MetricValue = sim.headline()?.let { Metrics.primary(it.rat, it.signal) } ?: continue
                    series.getOrPut(sim.subscriptionId) { TimedSeries(WINDOW_NS, MIN_SPACING_NS) }
                        .add(batch.elapsedNs, metric.value)
                }
                series.keys.retainAll(batch.items.map { it.subscriptionId }.toSet())
                _points.value = series.mapValues { it.value.snapshot() }
            }
        }
        // Demo values must not leak into real mode, or the other way round.
        scope.launch {
            registry.demoMode.collect {
                series.clear()
                _points.value = emptyMap()
            }
        }
    }

    private companion object {
        const val WINDOW_NS = 120_000_000_000L
        const val MIN_SPACING_NS = 500_000_000L
    }
}
