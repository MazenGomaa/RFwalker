package com.rfwalker.app.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.radio.wifi.AndroidWifiGateway
import com.rfwalker.app.radio.wifi.OuiRepository
import com.rfwalker.app.radio.wifi.AndroidRttGateway
import com.rfwalker.app.radio.wifi.RttController
import com.rfwalker.app.radio.wifi.RttUiState
import com.rfwalker.app.demo.DemoRttGateway
import com.rfwalker.app.demo.DemoP2pGateway
import com.rfwalker.app.radio.wifi.AndroidP2pGateway
import com.rfwalker.app.radio.wifi.P2pController
import com.rfwalker.app.radio.wifi.P2pUiState
import com.rfwalker.core.wifi.RttStats
import com.rfwalker.core.model.WifiPhoneCaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import com.rfwalker.core.wifi.OuiTable
import com.rfwalker.app.settings.SettingsRepository
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkLost
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.wifi.ApEntry
import com.rfwalker.core.wifi.RoamEvent
import com.rfwalker.core.wifi.RssiPoint
import com.rfwalker.core.wifi.TrafficRate
import com.rfwalker.core.wifi.WifiAggregator
import com.rfwalker.core.wifi.WifiRoam
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the Wi-Fi screen draws. [lastScanElapsedNs] is when the app got the newest scan list. */
data class WifiUiState(
    val aps: List<ApEntry> = emptyList(),
    val link: WifiLinkReading? = null,
    val linkElapsedNs: Long? = null,
    val linkHistory: List<RssiPoint> = emptyList(),
    val roams: List<RoamEvent> = emptyList(),
    val lastScanElapsedNs: Long? = null,
    val lastScanMeasuredNs: Long? = null,
    /** Wi-Fi interface traffic over the last link interval (derived from raw counters), and its 2-minute history. */
    val traffic: TrafficRate? = null,
    val trafficHistory: List<TrafficPoint> = emptyList(),
)

/** One traffic sample for the Connected tab graph. */
data class TrafficPoint(val elapsedNs: Long, val rxBytesPerSec: Double?, val txBytesPerSec: Double?)

/**
 * Folds the Wi-Fi source's batches into [WifiUiState] (live AP list with history, connected link, roams). It lives
 * as long as the Wi-Fi tab's back-stack entry, so 5-minute histories survive a switch to another tab.
 */
@HiltViewModel
class WifiViewModel @Inject constructor(
    private val registry: SourceRegistry,
    private val settings: SettingsRepository,
    ouiRepository: OuiRepository,
    private val gateway: AndroidWifiGateway,
    private val rttGateway: AndroidRttGateway,
    private val demoRtt: DemoRttGateway,
    private val p2pGateway: AndroidP2pGateway,
    private val demoP2p: DemoP2pGateway,
) : ViewModel() {
    val source = registry.wifi
    val oui: StateFlow<OuiTable> = ouiRepository.table

    /** This phone's Wi-Fi capabilities, read once per demo-mode state (fake ones in demo mode). */
    val phoneCaps: StateFlow<WifiPhoneCaps?> = registry.demoMode
        .map { demo -> if (demo) DEMO_CAPS else withContext(Dispatchers.IO) { runCatching { gateway.phoneCapabilities() }.getOrNull() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val demoMode: StateFlow<Boolean> = registry.demoMode
    val watched: StateFlow<Set<String>> = settings.watchedSsids.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val aggregator = WifiAggregator()
    private var link: WifiLinkReading? = null
    private var linkNs: Long? = null
    private val linkHistory = ArrayDeque<RssiPoint>()
    private val roams = ArrayDeque<RoamEvent>()
    private var scanNs: Long? = null
    private var measuredNs: Long? = null
    private var traffic: TrafficRate? = null
    private val trafficHistory = ArrayDeque<TrafficPoint>()

    /** Wi-Fi RTT: runs only while the user has "Measure distance" on and the Wi-Fi screen is visible. */
    private val rtt = RttController(viewModelScope)
    val rttState: StateFlow<RttUiState> = rtt.state

    fun setRtt(on: Boolean) {
        if (!on) { rtt.stop(); return }
        val g = if (registry.demoMode.value) demoRtt else rttGateway
        rtt.start(g) {
            val now = SystemClock.elapsedRealtimeNanos()
            RttStats.pickTargets(aggregator.entries(now).filter { it.missingForSec == null }.map { it.latest }, g.maxPeers())
        }
    }

    /** Wi-Fi Direct discovery: on demand from the Direct sub-view, about 2 minutes, stopped when leaving it. */
    private val p2p = P2pController(viewModelScope, SystemClock::elapsedRealtimeNanos, System::currentTimeMillis)
    val p2pState: StateFlow<P2pUiState> = p2p.state

    fun scanP2p() = p2p.scan(if (registry.demoMode.value) demoP2p else p2pGateway)
    fun stopP2p() = p2p.stop()

    override fun onCleared() { p2p.stop(); rtt.stop() }

    private val _state = MutableStateFlow(WifiUiState())
    val state: StateFlow<WifiUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            source.readings.collect { batch ->
                val aps = batch.items.filterIsInstance<WifiApReading>()
                val isLinkOnly = aps.isEmpty() && batch.items.isNotEmpty()
                if (!isLinkOnly) {
                    aggregator.onScan(batch.elapsedNs, aps)
                    scanNs = batch.elapsedNs
                    measuredNs = batch.measuredElapsedNs
                }
                for (item in batch.items) {
                    when (item) {
                        is WifiLinkReading -> {
                            WifiRoam.detect(link, item)?.let { roams.addFirst(it); while (roams.size > 10) roams.removeLast() }
                            item.counters?.let { now ->
                                traffic = TrafficRate.between(link?.counters, linkNs ?: 0, now, batch.elapsedNs)
                                traffic?.let { t -> trafficHistory.addLast(TrafficPoint(batch.elapsedNs, t.rxBytesPerSec, t.txBytesPerSec)) }
                                while (trafficHistory.isNotEmpty() && batch.elapsedNs - trafficHistory.first().elapsedNs > HISTORY_NS) {
                                    trafficHistory.removeFirst()
                                }
                            } ?: run { traffic = null }
                            link = item
                            linkNs = batch.elapsedNs
                            linkHistory.addLast(RssiPoint(batch.elapsedNs, item.rssiDbm.value))
                            while (linkHistory.isNotEmpty() && batch.elapsedNs - linkHistory.first().elapsedNs > HISTORY_NS) {
                                linkHistory.removeFirst()
                            }
                        }
                        WifiLinkLost -> { link = null; linkNs = batch.elapsedNs; traffic = null }
                        is WifiApReading -> Unit
                    }
                }
                publish()
            }
        }
        // The grey-out of missing APs needs time to pass even when no batch arrives.
        viewModelScope.launch {
            while (isActive) {
                delay(1000)
                if (scanNs != null) publish()
            }
        }
        // Real and demo data must not mix in one list.
        viewModelScope.launch {
            registry.demoMode.drop(1).collect {
                aggregator.clear(); link = null; linkNs = null; linkHistory.clear(); roams.clear(); scanNs = null; measuredNs = null
                traffic = null; trafficHistory.clear()
                rtt.stop(); rtt.clear(); p2p.stop(); p2p.clear()
                publish()
            }
        }
    }

    private fun publish() {
        _state.value = WifiUiState(
            aps = aggregator.entries(SystemClock.elapsedRealtimeNanos()),
            link = link,
            linkElapsedNs = linkNs,
            linkHistory = linkHistory.toList(),
            roams = roams.toList(),
            lastScanElapsedNs = scanNs,
            lastScanMeasuredNs = measuredNs,
            traffic = traffic,
            trafficHistory = trafficHistory.toList(),
        )
    }

    fun setWatched(ssid: String, watched: Boolean) {
        viewModelScope.launch { settings.setSsidWatched(ssid, watched) }
    }

    private companion object {
        const val HISTORY_NS = 120_000_000_000L
        val DEMO_CAPS = WifiPhoneCaps(
            bands = linkedMapOf("2.4 GHz" to true, "5 GHz" to true, "6 GHz" to true, "60 GHz" to false),
            standards = linkedMapOf("Wi-Fi 4 (n)" to true, "Wi-Fi 5 (ac)" to true, "Wi-Fi 6 (ax)" to true, "Wi-Fi 7 (be)" to true),
            security = linkedMapOf("WPA3-Personal (SAE)" to true, "Enhanced Open (OWE)" to true, "WPA3-Enterprise 192-bit" to false),
            features = linkedMapOf("Wi-Fi Direct (P2P)" to true, "RTT to access points" to true, "Wi-Fi Aware (NAN)" to true, "TDLS" to null),
            maxSignalLevel = 4,
            scanThrottleEnabled = true,
        )
    }
}
