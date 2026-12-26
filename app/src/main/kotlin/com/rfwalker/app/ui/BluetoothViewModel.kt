package com.rfwalker.app.ui

import android.os.SystemClock
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.recording.RecordingManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.demo.DemoBtInfoGateway
import com.rfwalker.app.demo.DemoClassicGateway
import com.rfwalker.app.demo.DemoGattGateway
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.settings.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import com.rfwalker.app.radio.ble.AndroidBleGateway
import com.rfwalker.app.radio.ble.AndroidBtExtrasGateway
import com.rfwalker.app.radio.ble.BtInfoGateway
import com.rfwalker.app.radio.ble.ClassicGateway
import com.rfwalker.app.radio.ble.ClassicScanController
import com.rfwalker.app.radio.ble.GattController
import com.rfwalker.app.radio.ble.GattGateway
import com.rfwalker.app.radio.ble.GattSnapshotHolder
import com.rfwalker.core.model.BtPhoneInfo
import com.rfwalker.core.model.GattSnapshot
import com.rfwalker.core.model.PairedSnapshot
import kotlinx.coroutines.Dispatchers
import com.rfwalker.core.ble.BleAddressKind
import com.rfwalker.core.ble.BleAggregator
import com.rfwalker.core.ble.BleDevice
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BleScanInfo
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.source.RadioSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the Bluetooth screen shows; rebuilt once per source batch (1 s) and on classic changes. */
data class BtUi(
    val devices: List<BleDevice> = emptyList(),
    val scan: BleScanInfo? = null,
    val nowNs: Long = 0,
)

/**
 * Bluetooth screen state: the [BleAggregator] fed by the BLE source and by "Scan classic" results. Memory only.
 * Tracking a device is the shared Track screen (`TrackViewModel`) since build 20.
 */
@HiltViewModel
class BluetoothViewModel @Inject constructor(
    private val registry: SourceRegistry,
    private val realClassic: AndroidBleGateway,
    private val demoClassic: DemoClassicGateway,
    private val realExtras: AndroidBtExtrasGateway,
    private val demoInfo: DemoBtInfoGateway,
    private val demoGatt: DemoGattGateway,
    private val gattHolder: GattSnapshotHolder,
    private val recording: RecordingManager,
    private val settings: SettingsRepository,
) : ViewModel() {
    /** Starred devices (address upper case → name when starred): survey targets, listed first. */
    val starred: StateFlow<Map<String, String?>> = settings.starredBle.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun setStarred(address: String, name: String?, kind: BleAddressKind?, on: Boolean) {
        viewModelScope.launch { settings.setStarred(address, name, kind, on) }
        RfwLog.i("BLE star ${if (on) "on" else "off"}: $address")
    }

    val source: RadioSource<BtReading> = registry.ble
    val demoMode = registry.demoMode

    private val lock = Any()
    private val agg = BleAggregator()
    private var scan: BleScanInfo? = null
    private val _ui = MutableStateFlow(BtUi())
    val ui: StateFlow<BtUi> = _ui.asStateFlow()

    /** Last batch's adverts, for the raw dump (the dump reads the source too; this is the Bluetooth screen's copy). */
    @Volatile var lastAdverts: List<BleAdvReading> = emptyList(); private set

    private val classic = ClassicScanController(SystemClock::elapsedRealtimeNanos, blocked = { recording.isRecording }) {
        RfwLog.i(it)
    }
    val classicState: StateFlow<ClassicScanController.Ui> = classic.state
    private var classicTimeout: Job? = null

    init {
        viewModelScope.launch {
            source.readings.collect { batch ->
                val adverts = batch.items.filterIsInstance<BleAdvReading>()
                synchronized(lock) {
                    agg.addAdverts(adverts)
                    batch.items.filterIsInstance<BleScanInfo>().lastOrNull()?.let { scan = it }
                }
                lastAdverts = adverts
                publish()
            }
        }
        // Real and demo devices must not mix.
        viewModelScope.launch {
            registry.demoMode.drop(1).collect {
                stopClassic()
                gatt.disconnect()
                stopPaired()
                _connectTarget.value = null
                _phone.value = null
                _paired.value = null
                synchronized(lock) { agg.clear(); scan = null }
                publish()
            }
        }
    }

    private fun publish() {
        val now = SystemClock.elapsedRealtimeNanos()
        _ui.value = synchronized(lock) {
            BtUi(agg.devices(now), scan, now)
        }
    }

    private fun classicGateway(): ClassicGateway = if (registry.demoMode.value) demoClassic else realClassic

    fun scanClassic() {
        classic.start(classicGateway()) { d ->
            synchronized(lock) { agg.addClassic(d) }
            publish()
        }
        classicTimeout?.cancel()
        classicTimeout = viewModelScope.launch { delay(CLASSIC_TIMEOUT_MS); classic.stop() }
    }

    fun stopClassic() {
        classicTimeout?.cancel()
        classic.stop()
    }

    // ---- Build 16: Phone, Paired, Connect ----

    private val infoGateway: BtInfoGateway get() = if (registry.demoMode.value) demoInfo else realExtras
    private val gattGateway: GattGateway get() = if (registry.demoMode.value) demoGatt else realExtras

    private val _phone = MutableStateFlow<BtPhoneInfo?>(null)
    val phone: StateFlow<BtPhoneInfo?> = _phone.asStateFlow()

    private val _paired = MutableStateFlow<PairedSnapshot?>(null)
    val paired: StateFlow<PairedSnapshot?> = _paired.asStateFlow()
    private var pairedHandle: AutoCloseable? = null

    private val gatt = GattController(SystemClock::elapsedRealtimeNanos) { RfwLog.i(it) }
    val gattState: StateFlow<GattSnapshot> = gatt.state

    /** Address picked with a Connect button; the Connect page shows it. */
    init {
        viewModelScope.launch { gatt.state.collect { gattHolder.last.value = it } }
    }

    private val _connectTarget = MutableStateFlow<String?>(null)
    val connectTarget: StateFlow<String?> = _connectTarget.asStateFlow()
    private var connectPageActive = false
    private var rssiJob: Job? = null
    private var timeoutJob: Job? = null

    fun refreshPhone() {
        val g = infoGateway
        viewModelScope.launch(Dispatchers.Default) { _phone.value = runCatching { g.phoneInfo() }.getOrNull() }
    }

    /** Paired devices + profile proxies, only while the Paired page is the settled page. */
    fun startPaired() {
        if (pairedHandle != null) return
        pairedHandle = runCatching { infoGateway.paired { _paired.value = it } }
            .onFailure { RfwLog.i("BT paired read failed: $it") }.getOrNull()
    }

    fun stopPaired() {
        pairedHandle?.let { runCatching { it.close() } }
        pairedHandle = null
    }

    /** Connect button: remember the device and connect at once (the screen moves to the Connect page). */
    fun selectConnect(address: String) {
        if (_connectTarget.value != address) gatt.disconnect()
        _connectTarget.value = address
        connect()
    }

    fun connect() {
        val address = _connectTarget.value ?: return
        val type = synchronized(lock) { agg.device(address, SystemClock.elapsedRealtimeNanos())?.latest?.addressType }
        gatt.connect(gattGateway, address, type)
        timeoutJob?.cancel()
        timeoutJob = viewModelScope.launch { delay(GattController.CONNECT_TIMEOUT_MS); gatt.onConnectTimeout() }
    }

    fun disconnect() {
        timeoutJob?.cancel()
        gatt.disconnect()
    }

    fun readChar(serviceInstance: Int, charInstance: Int) = gatt.read(serviceInstance, charInstance)

    /** Settled-page changes: RSSI every second while the Connect page shows; leaving it disconnects. */
    fun setConnectPageActive(active: Boolean) {
        if (active == connectPageActive) return
        connectPageActive = active
        rssiJob?.cancel()
        if (active) {
            rssiJob = viewModelScope.launch { while (true) { delay(GattController.RSSI_INTERVAL_MS); gatt.tickRssi() } }
        } else {
            disconnect()
        }
    }

    override fun onCleared() {
        stopClassic()
        stopPaired()
        disconnect()
    }

    companion object {
        /** The inquiry ends by itself after about 12 s; this only catches a missing "finished" broadcast. */
        const val CLASSIC_TIMEOUT_MS = 20_000L
    }
}
