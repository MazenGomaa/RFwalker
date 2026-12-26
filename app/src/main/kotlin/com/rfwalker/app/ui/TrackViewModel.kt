package com.rfwalker.app.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.settings.TrackPrefs
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.ble.BleFreshness
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiLinkLost
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.survey.Timeline
import com.rfwalker.core.track.TrackMode
import com.rfwalker.core.track.TrackPick
import com.rfwalker.core.track.TrackSample
import com.rfwalker.core.track.TrackSeries
import com.rfwalker.core.track.TrackStale
import com.rfwalker.core.track.TrackTarget
import com.rfwalker.core.track.TrackValue
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The four radio sources and demo mode, as the Track screen needs them ([com.rfwalker.app.radio.SourceRegistry]). */
interface TrackSources {
    val cellular: RadioSource<SimCellReading>
    val wifi: RadioSource<WifiReading>
    val ble: RadioSource<BtReading>
    val gnss: RadioSource<GnssReading>
    val demoMode: StateFlow<Boolean>
}

/**
 * What the Track screen shows. [target] is null when the route text did not parse. [value] is the last value found
 * (kept while stale, so it can be shown greyed); [notSeenS] is set only while [stale]. [connected] is true when a
 * Wi-Fi value comes from the connected link.
 */
data class TrackUi(
    val target: TrackTarget?,
    val value: TrackValue? = null,
    val samples: List<TrackSample> = emptyList(),
    val nowNs: Long = 0,
    val stale: Boolean = false,
    val notSeenS: Long? = null,
    val statusLine: String? = null,
    val connected: Boolean = false,
    val mode: TrackMode = TrackMode.FAST,
)

/**
 * One target from route `track/{target}`: picks its value from every batch of its radio's source, smooths it and
 * keeps 2 minutes of history. Never records anything. Memory only.
 */
@HiltViewModel
class TrackViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val sources: TrackSources,
    private val time: TimeSource,
    private val prefs: TrackPrefs,
) : ViewModel() {
    val target: TrackTarget? = saved.get<String>("target")?.let { TrackTarget.parse(it) }

    /** The screen holds this source while it is shown (null for an unknown target). */
    val source: RadioSource<*>? = when (target) {
        is TrackTarget.Ble -> sources.ble
        is TrackTarget.WifiAp -> sources.wifi
        is TrackTarget.Cell -> sources.cellular
        is TrackTarget.GnssSat -> sources.gnss
        null -> null
    }

    val demoMode: StateFlow<Boolean> = sources.demoMode

    private val lock = Any()
    private var mode = TrackMode.FAST
    private val series = TrackSeries(mode.alpha)
    private var last: TrackValue? = null
    private var connected = false
    private var linkNs: Long? = null
    private var lastScanNs: Long? = null
    private var scanGapNs: Long? = null

    private val _ui = MutableStateFlow(TrackUi(target))
    val ui: StateFlow<TrackUi> = _ui.asStateFlow()

    init {
        RfwLog.i("Track: ${target?.text ?: "unknown target"}")
        viewModelScope.launch {
            // Settings emit after every edit; only a real change may recompute the history.
            prefs.trackMode.distinctUntilChanged().collect { m ->
                synchronized(lock) { mode = m; series.setAlpha(m.alpha) }
                publish()
            }
        }
        source?.let { s ->
            viewModelScope.launch { s.readings.collect { onBatch(it) } }
            viewModelScope.launch { s.status.collect { publish() } }
        }
        // Real and demo values must not mix.
        viewModelScope.launch {
            sources.demoMode.drop(1).collect {
                synchronized(lock) { series.clear(); last = null; connected = false; linkNs = null; lastScanNs = null; scanGapNs = null }
                publish()
            }
        }
        // Age and stale state move on even when no batch arrives.
        viewModelScope.launch { while (true) { delay(1_000); publish() } }
    }

    private fun onBatch(batch: ReadingBatch<*>) {
        val items = batch.items
        synchronized(lock) {
            when (val t = target) {
                is TrackTarget.Ble -> {
                    val adverts = items.filterIsInstance<BleAdvReading>()
                    // Every advert of the device in this batch, oldest first, so smoothing sees each one.
                    // Adverts without an RSSI (127 = not available) are not values.
                    adverts.filter { it.address.equals(t.address, ignoreCase = true) }.sortedBy { it.timestampNs }
                        .forEach { a -> a.rssiDbm?.let { series.add(a.timestampNs, it.value.toDouble()) } }
                    TrackPick.ble(t, adverts)?.let { last = it }
                }
                is TrackTarget.WifiAp -> {
                    // TrackPick prefers the link reading, so the value is the link's exactly when the link matches.
                    val fromLink = items.filterIsInstance<WifiLinkReading>().any { it.bssid?.lowercase() == t.bssid }
                    if (fromLink) linkNs = batch.elapsedNs
                    else if (items.any { it is WifiLinkReading || it is WifiLinkLost }) linkNs = null
                    TrackPick.wifi(t, items.filterIsInstance<WifiReading>(), batch.elapsedNs)?.let { v ->
                        if (!fromLink) {
                            val prev = lastScanNs
                            if (prev != null && v.measuredNs > prev) scanGapNs = v.measuredNs - prev
                            lastScanNs = v.measuredNs
                        }
                        // Scans arrive in their own batches: they take over only when the link is gone or stale.
                        val linkFresh = linkNs?.let { batch.elapsedNs - it <= WIFI_LINK_STALE_NS } ?: false
                        if (fromLink || !linkFresh) { connected = fromLink; accept(v) }
                    }
                }
                is TrackTarget.Cell -> TrackPick.cell(t, items.filterIsInstance<SimCellReading>())?.let { accept(it) }
                is TrackTarget.GnssSat -> TrackPick.gnss(t, items.filterIsInstance<GnssReading>(), batch.elapsedNs)?.let { accept(it) }
                null -> Unit
            }
        }
        publish()
    }

    private fun accept(v: TrackValue) {
        series.add(v.measuredNs, v.raw)
        last = v
    }

    /** Fast or Smooth, remembered; the graph, the value and the beep follow it. */
    fun setMode(mode: TrackMode) { viewModelScope.launch { prefs.setTrackMode(mode) } }

    /** Recomputes age and stale state at the current time (also called every second). */
    fun refresh() = publish()

    private fun publish() {
        val now = time.elapsedNs()
        _ui.value = synchronized(lock) {
            val v = last
            val stale = v != null && now - v.measuredNs > staleNs(v.measuredNs)
            TrackUi(
                target, v, series.samples(now), now, stale,
                notSeenS = if (stale) ((now - v!!.measuredNs) / 1_000_000_000L).coerceAtLeast(0) else null,
                statusLine = statusLine(now), connected = connected, mode = mode,
            )
        }
    }

    private fun staleNs(measuredNs: Long): Long = when (target) {
        is TrackTarget.Ble -> BleFreshness.TRACK_STALE_NS
        is TrackTarget.WifiAp -> if (connected) WIFI_LINK_STALE_NS else {
            // While Android throttles scans, the next value cannot come before the next allowed scan.
            val next = (source?.status?.value as? SourceStatus.Throttled)?.nextAllowedAtElapsedMs?.times(1_000_000L)
            TrackStale.wifiScanNs(scanGapNs, measuredNs, next)
        }
        is TrackTarget.Cell -> Timeline.CELL_MAX_GAP_NS
        is TrackTarget.GnssSat -> GNSS_STALE_NS
        null -> Long.MAX_VALUE
    }

    private fun statusLine(nowNs: Long): String? {
        if (target !is TrackTarget.WifiAp) return null
        val st = source?.status?.value
        if (st is SourceStatus.Throttled) {
            val s = ((st.nextAllowedAtElapsedMs - nowNs / 1_000_000) / 1000).coerceAtLeast(0)
            return "Wi-Fi scans throttled by Android · next scan in $s s"
        }
        if (connected) return "Connected AP · link value every second"
        val gap = scanGapNs?.let { " · about every ${it / 1_000_000_000L} s" } ?: ""
        return "From Wi-Fi scans$gap"
    }

    companion object {
        const val WIFI_LINK_STALE_NS = 3_000_000_000L
        const val GNSS_STALE_NS = 3_000_000_000L
    }
}
