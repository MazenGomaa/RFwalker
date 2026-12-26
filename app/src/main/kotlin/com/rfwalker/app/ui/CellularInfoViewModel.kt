package com.rfwalker.app.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.demo.DemoCellularInfoGateway
import com.rfwalker.app.demo.DemoMobileNetworkGateway
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.radio.cellular.AndroidCellularInfoGateway
import com.rfwalker.app.radio.cellular.AndroidMobileNetworkGateway
import com.rfwalker.app.radio.cellular.CellularInfoGateway
import com.rfwalker.app.radio.cellular.MobileNetworkGateway
import com.rfwalker.app.settings.SettingsRepository
import com.rfwalker.core.cellular.TrafficSample
import com.rfwalker.core.cellular.TrafficTracker
import com.rfwalker.core.model.CarrierConfigEntry
import com.rfwalker.core.model.CellularPhoneCaps
import com.rfwalker.core.model.EmergencyNumberInfo
import com.rfwalker.core.model.MobileNetwork
import com.rfwalker.core.model.SimDetails
import com.rfwalker.core.wifi.TrafficRate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The SIM chip asks for the phone number permission once, and never in demo mode (which would use up the one ask). */
internal fun shouldAskPhoneNumber(demo: Boolean, asked: Boolean, granted: Boolean): Boolean = !demo && !asked && !granted

/** Live traffic of one interface: the newest rate and its 2-minute history. */
data class MobileTraffic(val rate: TrafficRate?, val history: List<TrafficSample>)

/**
 * Build 11 values that are read on demand (SIM chip, Network and Phone sub-views). Nothing here is polled except the
 * byte counters, once a second, while the Network sub-view is on screen.
 */
@HiltViewModel
class CellularInfoViewModel @Inject constructor(
    private val registry: SourceRegistry,
    private val settings: SettingsRepository,
    private val realInfo: AndroidCellularInfoGateway,
    private val demoInfo: DemoCellularInfoGateway,
    private val realNet: AndroidMobileNetworkGateway,
    private val demoNet: DemoMobileNetworkGateway,
) : ViewModel() {
    private fun info(): CellularInfoGateway = if (registry.demoMode.value) demoInfo else realInfo
    private fun net(): MobileNetworkGateway = if (registry.demoMode.value) demoNet else realNet

    private val _sims = MutableStateFlow<Map<Int, SimDetails>>(emptyMap())
    val sims: StateFlow<Map<Int, SimDetails>> = _sims.asStateFlow()
    /** Per SIM: the config entries, or null when the platform refused. Missing key = not loaded yet. */
    private val _configs = MutableStateFlow<Map<Int, List<CarrierConfigEntry>?>>(emptyMap())
    val configs: StateFlow<Map<Int, List<CarrierConfigEntry>?>> = _configs.asStateFlow()
    private val _emergency = MutableStateFlow<Map<Int, List<EmergencyNumberInfo>>?>(null)
    val emergency: StateFlow<Map<Int, List<EmergencyNumberInfo>>?> = _emergency.asStateFlow()
    private val _phone = MutableStateFlow<CellularPhoneCaps?>(null)
    val phone: StateFlow<CellularPhoneCaps?> = _phone.asStateFlow()

    val demoMode: StateFlow<Boolean> = registry.demoMode
    val phoneNumberAsked: StateFlow<Boolean> = settings.phoneNumberAsked.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setPhoneNumberAsked() { viewModelScope.launch { settings.setPhoneNumberAsked(true) } }

    private val wantedSims = mutableSetOf<Int>()
    private var phoneWanted = false

    /** SIM chip opened: read SIM / carrier info and carrier config for this SIM. */
    fun loadSim(subscriptionId: Int) {
        wantedSims += subscriptionId
        viewModelScope.launch {
            val g = info()
            val details = withContext(Dispatchers.IO) { g.simDetails(subscriptionId) }
            val config = withContext(Dispatchers.IO) { g.carrierConfig(subscriptionId) }
            _sims.update { if (details == null) it - subscriptionId else it + (subscriptionId to details) }
            _configs.update { it + (subscriptionId to config) }
        }
    }

    /** Phone sub-view opened: capabilities and emergency numbers. */
    fun loadPhone() {
        phoneWanted = true
        viewModelScope.launch {
            val g = info()
            _phone.value = withContext(Dispatchers.IO) { g.phoneCaps() }
            _emergency.value = withContext(Dispatchers.IO) { g.emergencyNumbers() }
        }
    }

    private fun reloadAll() {
        wantedSims.toList().forEach { loadSim(it) }
        if (phoneWanted) loadPhone()
    }

    /** While the Cellular screen is visible: reload on subscription or carrier config changes. */
    fun watch(): AutoCloseable = info().observeChanges { viewModelScope.launch { reloadAll() } }

    // ---- Network sub-view ----

    private val _networks = MutableStateFlow<List<MobileNetwork>>(emptyList())
    val networks: StateFlow<List<MobileNetwork>> = _networks.asStateFlow()
    private val _traffic = MutableStateFlow<Map<String, MobileTraffic>>(emptyMap())
    val traffic: StateFlow<Map<String, MobileTraffic>> = _traffic.asStateFlow()
    private var netHandle: AutoCloseable? = null
    private var tick: Job? = null
    private val trackers = HashMap<String, TrafficTracker>()

    fun startNetwork() {
        if (netHandle != null) return
        val g = net()
        netHandle = runCatching { g.observe { list -> _networks.value = list } }.getOrNull()
        tick = viewModelScope.launch {
            while (isActive) {
                sample(g)
                delay(1_000)
            }
        }
    }

    fun stopNetwork() {
        netHandle?.runCatching { close() }
        netHandle = null
        tick?.cancel()
        tick = null
        trackers.clear()
        _networks.value = emptyList()
        _traffic.value = emptyMap()
    }

    private suspend fun sample(g: MobileNetworkGateway) {
        val ifaces = _networks.value.mapNotNull { it.net.interfaceName }.distinct()
        val now = SystemClock.elapsedRealtimeNanos()
        val counters = withContext(Dispatchers.IO) {
            ifaces.associateWith { g.counters(it) } + (AndroidMobileNetworkGateway.TOTAL_MOBILE to g.totalMobile())
        }
        trackers.keys.retainAll(counters.keys)
        _traffic.value = counters.mapNotNull { (name, c) ->
            c ?: return@mapNotNull null
            val t = trackers.getOrPut(name) { TrafficTracker() }
            val rate = t.add(c, now)
            name to MobileTraffic(rate, t.history())
        }.toMap()
    }

    init {
        // Real and demo values must not mix.
        viewModelScope.launch {
            registry.demoMode.drop(1).collect {
                val netOn = netHandle != null
                stopNetwork()
                _sims.value = emptyMap(); _configs.value = emptyMap(); _phone.value = null; _emergency.value = null
                reloadAll()
                if (netOn) startNetwork()
            }
        }
    }

    override fun onCleared() = stopNetwork()
}
