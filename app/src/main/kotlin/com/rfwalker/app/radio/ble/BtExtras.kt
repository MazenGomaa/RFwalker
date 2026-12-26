package com.rfwalker.app.radio.ble

import com.rfwalker.core.ble.BtLabels
import com.rfwalker.core.ble.GattValues
import com.rfwalker.core.ble.RssiSample
import com.rfwalker.core.model.BtPhoneInfo
import com.rfwalker.core.model.GattCharReading
import com.rfwalker.core.model.GattPhase
import com.rfwalker.core.model.GattServiceReading
import com.rfwalker.core.model.GattSnapshot
import com.rfwalker.core.model.PairedSnapshot
import com.rfwalker.core.units.Dbm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The last GATT snapshot of the Bluetooth screen, kept in memory so the raw dump (another screen) can show it. */
@javax.inject.Singleton
class GattSnapshotHolder @javax.inject.Inject constructor() {
    val last = MutableStateFlow(GattSnapshot())
}

/** This phone's adapter and its paired devices (public `BluetoothAdapter` / profile-proxy API). */
interface BtInfoGateway {
    fun phoneInfo(): BtPhoneInfo

    /**
     * Bonded devices + connected profiles. Profile proxies arrive async, so [onResult] may be called more than once
     * (first without profile data, then complete). Closing releases every proxy.
     */
    fun paired(onResult: (PairedSnapshot) -> Unit): AutoCloseable
}

/** `BluetoothGattCallback`, reduced to plain types. Called on a binder thread. */
interface GattListener {
    fun onConnection(status: Int, connected: Boolean)
    fun onServices(status: Int, services: List<GattServiceReading>)
    fun onRead(serviceInstance: Int, charInstance: Int, status: Int, value: ByteArray?)
    fun onRssi(status: Int, rssiDbm: Int)
    fun onMtu(status: Int, mtuBytes: Int)
    fun onPhy(status: Int, txPhy: Int, rxPhy: Int)
}

/** One GATT client. Each call returns false when the platform refused to start it. [close] = disconnect + close. */
interface GattHandle : AutoCloseable {
    fun discoverServices(): Boolean
    fun read(serviceInstance: Int, charInstance: Int): Boolean
    fun readRssi(): Boolean
    fun requestMtu(mtuBytes: Int): Boolean
    fun readPhy(): Boolean
    override fun close()
}

interface GattGateway {
    /**
     * `connectGatt(autoConnect = false, TRANSPORT_LE)`; `getRemoteLeDevice(address, type)` on API 33+ when the advert's
     * address type is known, else `getRemoteDevice`. Throws when it cannot start.
     */
    fun connect(address: String, addressType: Int?, listener: GattListener): GattHandle
}

/**
 * The Connect page's GATT client (owner decisions 2026-11-09): connect on tap only, MTU 517 → discover → PHY → read the
 * usual open characteristics ([GattValues.autoRead]); every other read only on the user's tap. Never pairs, writes or
 * subscribes. One operation in flight at a time (Android drops a second one). RSSI on [tickRssi] (1 s from the
 * ViewModel) only when nothing else is in flight or queued. Any end of the connection clears the queue and closes the
 * handle once; callbacks of an older handle are ignored (session counter).
 */
class GattController(private val nowNs: () -> Long, private val log: (String) -> Unit = {}) {
    private sealed interface Op {
        data object Mtu : Op
        data object Discover : Op
        data object Phy : Op
        data object Rssi : Op
        data class Read(val service: Int, val char: Int) : Op
    }

    private val _state = MutableStateFlow(GattSnapshot())
    val state: StateFlow<GattSnapshot> = _state.asStateFlow()

    private val lock = Any()
    private var handle: GattHandle? = null
    private var session = 0
    private val queue = ArrayDeque<Op>()
    private var inFlight: Op? = null
    private var inFlightSinceNs = 0L
    private var smoothed: Double? = null

    fun connect(gateway: GattGateway, address: String, addressType: Int?) {
        val my = synchronized(lock) {
            closeLocked()
            smoothed = null
            _state.value = GattSnapshot(address = address, phase = GattPhase.CONNECTING, message = "Connecting…")
            ++session
        }
        log("GATT connect $address")
        val h = try {
            gateway.connect(address, addressType, Listener(my))
        } catch (e: SecurityException) {
            fail(my, "Failed: missing Bluetooth permission"); return
        } catch (e: RuntimeException) {
            fail(my, "Failed: ${e.message ?: e.javaClass.simpleName}"); return
        }
        val stale = synchronized(lock) { if (my != session || _state.value.phase != GattPhase.CONNECTING) true else { handle = h; false } }
        if (stale) runCatching { h.close() }
    }

    /** The Read button. Ignored unless connected, or when that characteristic is already queued. */
    fun read(serviceInstance: Int, charInstance: Int) = synchronized(lock) {
        if (_state.value.phase != GattPhase.CONNECTED) return@synchronized
        val op = Op.Read(serviceInstance, charInstance)
        if (op == inFlight || op in queue) return@synchronized
        queue.addLast(op)
        markReading(serviceInstance, charInstance, true)
        issueNextLocked()
    }

    fun tickRssi() = synchronized(lock) {
        // An operation the device never answers would block the queue forever: give it up after OP_TIMEOUT_NS.
        val stuck = inFlight
        if (stuck != null && nowNs() - inFlightSinceNs > OP_TIMEOUT_NS) {
            inFlight = null
            if (stuck is Op.Read) markReading(stuck.service, stuck.char, false)
            log("GATT operation without answer dropped: $stuck")
            issueNextLocked()
        }
        if (_state.value.phase != GattPhase.CONNECTED || inFlight != null || queue.isNotEmpty()) return@synchronized
        queue.addLast(Op.Rssi)
        issueNextLocked()
    }

    /** User or page left: close and keep the last values on screen. */
    fun disconnect() {
        synchronized(lock) {
            if (handle == null && _state.value.phase !in ACTIVE) return
            session++
            closeLocked()
            _state.value = _state.value.copy(phase = GattPhase.DISCONNECTED, message = "Disconnected", services = clearReading(_state.value.services))
        }
        log("GATT disconnected by the app")
    }

    /** Called by the ViewModel 15 s after [connect]; acts only while still connecting or discovering. */
    fun onConnectTimeout() {
        val my = synchronized(lock) {
            val p = _state.value.phase
            if (p != GattPhase.CONNECTING && p != GattPhase.DISCOVERING) return
            session
        }
        fail(my, "Failed: connection timeout (no answer in 15 s)")
    }

    private fun fail(my: Int, message: String) {
        synchronized(lock) {
            if (my != session) return
            session++
            closeLocked()
            _state.value = _state.value.copy(phase = GattPhase.FAILED, message = message, services = clearReading(_state.value.services))
        }
        log("GATT $message")
    }

    private fun ended(my: Int, status: Int) {
        val wasConnected = synchronized(lock) { _state.value.phase == GattPhase.CONNECTED || _state.value.connectedNs != null }
        if (!wasConnected) { fail(my, "Failed: ${BtLabels.connectionStatus(status)} ($status)"); return }
        val msg = "Disconnected: ${BtLabels.disconnectReason(status)} ($status)"
        synchronized(lock) {
            if (my != session) return
            session++
            closeLocked()
            _state.value = _state.value.copy(phase = GattPhase.DISCONNECTED, lastStatus = status, message = msg, services = clearReading(_state.value.services))
        }
        log("GATT $msg")
    }

    private fun closeLocked() {
        queue.clear()
        inFlight = null
        handle?.let { h -> handle = null; runCatching { h.close() } }
    }

    private fun issueNextLocked() {
        val h = handle ?: return
        while (inFlight == null && queue.isNotEmpty()) {
            val op = queue.removeFirst()
            inFlight = op
            inFlightSinceNs = nowNs()
            val ok = runCatching {
                when (op) {
                    Op.Mtu -> h.requestMtu(MTU_BYTES)
                    Op.Discover -> h.discoverServices()
                    Op.Phy -> h.readPhy()
                    Op.Rssi -> h.readRssi()
                    is Op.Read -> h.read(op.service, op.char)
                }
            }.getOrDefault(false)
            if (!ok) {
                inFlight = null
                when (op) {
                    is Op.Read -> updateChar(op.service, op.char) { it.copy(reading = false, readStatus = null) }
                    // MTU refused: discovery is already queued behind it, so just go on.
                    Op.Discover -> _state.value = _state.value.copy(phase = GattPhase.CONNECTED, message = "Service discovery could not start")
                    else -> Unit
                }
            }
        }
    }

    /** Finishes [op] if it is the one in flight, then issues the next. */
    private inline fun complete(my: Int, op: Op, block: () -> Unit) = synchronized(lock) {
        if (my != session || inFlight != op) return@synchronized
        inFlight = null
        block()
        issueNextLocked()
    }

    private fun markReading(s: Int, c: Int, on: Boolean) = updateChar(s, c) { it.copy(reading = on) }

    private fun updateChar(s: Int, c: Int, f: (GattCharReading) -> GattCharReading) {
        val st = _state.value
        _state.value = st.copy(services = st.services.map { svc ->
            if (svc.instance != s) svc else svc.copy(characteristics = svc.characteristics.map { if (it.instance == c) f(it) else it })
        })
    }

    private fun clearReading(services: List<GattServiceReading>) =
        services.map { s -> s.copy(characteristics = s.characteristics.map { if (it.reading) it.copy(reading = false) else it }) }

    private inner class Listener(private val my: Int) : GattListener {
        override fun onConnection(status: Int, connected: Boolean) {
            if (synchronized(lock) { my != session }) return
            if (status == 0 && connected) {
                synchronized(lock) {
                    if (my != session || _state.value.phase != GattPhase.CONNECTING) return
                    _state.value = _state.value.copy(phase = GattPhase.DISCOVERING, lastStatus = 0, connectedNs = nowNs(), message = "Connected, reading services…")
                    queue.addLast(Op.Mtu)
                    queue.addLast(Op.Discover)
                    issueNextLocked()
                }
                log("GATT connected")
            } else {
                ended(my, status)
            }
        }

        override fun onMtu(status: Int, mtuBytes: Int) = complete(my, Op.Mtu) {
            if (status == 0) _state.value = _state.value.copy(mtuBytes = mtuBytes)
        }

        override fun onServices(status: Int, services: List<GattServiceReading>) = complete(my, Op.Discover) {
            if (status != 0) {
                _state.value = _state.value.copy(phase = GattPhase.CONNECTED, message = "Service discovery failed: ${BtLabels.gattStatus(status)} ($status)")
                return@complete
            }
            val auto = services.flatMap { s -> s.characteristics.filter { GattValues.autoRead(s.uuid, it.uuid, it.properties) } }
            val autoKeys = auto.map { it.serviceInstance to it.instance }.toSet()
            _state.value = _state.value.copy(
                phase = GattPhase.CONNECTED, message = "Connected",
                services = services.map { s -> s.copy(characteristics = s.characteristics.map { it.copy(reading = (s.instance to it.instance) in autoKeys) }) },
            )
            queue.addLast(Op.Phy)
            auto.forEach { queue.addLast(Op.Read(it.serviceInstance, it.instance)) }
        }

        override fun onPhy(status: Int, txPhy: Int, rxPhy: Int) = complete(my, Op.Phy) {
            if (status == 0) _state.value = _state.value.copy(txPhy = txPhy, rxPhy = rxPhy)
        }

        override fun onRead(serviceInstance: Int, charInstance: Int, status: Int, value: ByteArray?) =
            complete(my, Op.Read(serviceInstance, charInstance)) {
                val now = nowNs()
                updateChar(serviceInstance, charInstance) {
                    it.copy(reading = false, readStatus = status, readNs = now, value = if (status == 0) value else it.value)
                }
            }

        override fun onRssi(status: Int, rssiDbm: Int) = complete(my, Op.Rssi) {
            if (status != 0) return@complete
            val now = nowNs()
            val ema = smoothed?.let { ALPHA * rssiDbm + (1 - ALPHA) * it } ?: rssiDbm.toDouble()
            smoothed = ema
            val st = _state.value
            val hist = (st.rssiHistory + RssiSample(now, rssiDbm, ema)).filter { now - it.elapsedNs <= HISTORY_NS }
            _state.value = st.copy(rssiDbm = Dbm(rssiDbm), rssiNs = now, rssiHistory = hist)
        }
    }

    companion object {
        const val MTU_BYTES = 517
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val RSSI_INTERVAL_MS = 1_000L
        private const val OP_TIMEOUT_NS = 5_000_000_000L
        private const val ALPHA = 0.3
        private const val HISTORY_NS = 120_000_000_000L
        private val ACTIVE = setOf(GattPhase.CONNECTING, GattPhase.DISCOVERING, GattPhase.CONNECTED)
    }
}
