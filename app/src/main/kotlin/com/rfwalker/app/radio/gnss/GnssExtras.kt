package com.rfwalker.app.radio.gnss

import com.rfwalker.core.model.GnssAntenna
import com.rfwalker.core.model.GnssMeasurementEvent
import com.rfwalker.core.model.GnssPhoneInfo
import com.rfwalker.core.model.NavMessageReading
import com.rfwalker.core.model.NmeaSentence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The GNSS APIs beyond the status callback (raw measurements, phone info, antenna info), with plain types.
 * The real one is [AndroidGnssExtrasGateway]. Callbacks may come on any thread.
 */
interface GnssExtrasGateway {
    /**
     * Registers the raw-measurement callback. Returns null when the platform refuses (`register…` false: the chip
     * has no measurements). Closing the handle unregisters it. Throws SecurityException without permission.
     */
    fun startMeasurements(fullTracking: Boolean, onEvent: (GnssMeasurementEvent) -> Unit): AutoCloseable?

    /** Hardware model/year, capabilities, signal types and antenna list, read now. */
    fun phoneInfo(): GnssPhoneInfo

    /** Antenna-info listener; null when not supported. */
    fun startAntennaInfo(onAntennas: (List<GnssAntenna>) -> Unit): AutoCloseable?

    /** NMEA listener; null when the platform refuses. Throws SecurityException without permission. */
    fun startNmea(onSentence: (NmeaSentence) -> Unit): AutoCloseable?

    /** Navigation-message callback; null when the platform refuses. Throws SecurityException without permission. */
    fun startNavMessages(onMessage: (NavMessageReading) -> Unit): AutoCloseable?
}

/**
 * A platform stream (NMEA, navigation messages) shown on the GNSS screen: [start] registers once, [stop] removes at
 * once, a session counter drops late callbacks. Items go into a memory log ([add]); the screen state ([snapshot])
 * is published at most every [publishEveryNs] so a burst of sentences does not redraw the screen each time.
 */
class GnssStreamController<T, S>(
    private val name: String,
    initial: S,
    private val add: (T) -> Unit,
    private val snapshot: () -> S,
    private val reset: () -> Unit,
    private val nowNs: () -> Long,
    private val log: (String) -> Unit = {},
    private val publishEveryNs: Long = 250_000_000L,
) {
    data class Ui<S>(val running: Boolean = false, val supported: Boolean? = null, val message: String? = null, val data: S)

    private val _state = MutableStateFlow(Ui(data = initial))
    val state: StateFlow<Ui<S>> = _state.asStateFlow()
    private val lock = Any()
    private var handle: AutoCloseable? = null
    private var session = 0
    private var lastPublishNs = Long.MIN_VALUE
    private var count = 0L

    fun start(register: ((T) -> Unit) -> AutoCloseable?) = synchronized(lock) {
        if (handle != null) return
        val mine = ++session
        val h = try {
            register { onItem(mine, it) }
        } catch (e: SecurityException) {
            _state.update { it.copy(running = false, message = "Location permission is needed for $name") }
            log("GNSS $name refused: $e"); return
        } catch (e: RuntimeException) {
            _state.update { it.copy(running = false, message = "$name failed: ${e.message ?: e.javaClass.simpleName}") }
            log("GNSS $name failed: $e"); return
        }
        if (h == null) {
            _state.update { it.copy(running = false, supported = false, message = "This phone does not give $name") }
            log("GNSS $name not supported"); return
        }
        handle = h
        count = 0
        _state.update { it.copy(running = true, supported = true, message = null) }
        log("GNSS $name started")
    }

    private fun onItem(mine: Int, item: T) = synchronized(lock) {
        if (mine != session) return
        add(item)
        count++
        val now = nowNs()
        if (lastPublishNs == Long.MIN_VALUE || now - lastPublishNs >= publishEveryNs) {
            lastPublishNs = now
            _state.update { it.copy(data = snapshot()) }
        }
    }

    fun stop() = synchronized(lock) {
        session++
        val h = handle ?: return
        handle = null
        runCatching { h.close() }
        _state.update { it.copy(running = false, data = snapshot()) }
        log("GNSS $name stopped ($count received)")
    }

    fun clear() = synchronized(lock) {
        reset()
        lastPublishNs = Long.MIN_VALUE
        _state.update { Ui(data = snapshot()) }
    }
}

data class GnssMeasurementUiState(
    val running: Boolean = false,
    val fullTrackingRequested: Boolean = false,
    /** False after the platform refused the callback; null before the first try. */
    val supported: Boolean? = null,
    val message: String? = null,
    val latest: GnssMeasurementEvent? = null,
    val events: Long = 0,
    /** Events in the last 5 s divided by 5. */
    val eventsPerSecond: Double? = null,
)

/**
 * Raw measurements while the Measurements page is shown: [start] registers, [stop] removes at once (no linger).
 * [setFullTracking] re-registers with the new request. A session counter drops callbacks that arrive after a stop.
 */
class GnssMeasurementController(
    private val nowNs: () -> Long,
    private val log: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(GnssMeasurementUiState())
    val state: StateFlow<GnssMeasurementUiState> = _state.asStateFlow()
    private val lock = Any()
    private var handle: AutoCloseable? = null
    private var gateway: GnssExtrasGateway? = null
    private var session = 0
    private val recentNs = ArrayDeque<Long>()

    fun start(gateway: GnssExtrasGateway) = synchronized(lock) {
        if (handle != null && this.gateway === gateway) return
        closeLocked()
        this.gateway = gateway
        register(gateway, _state.value.fullTrackingRequested)
    }

    /** Must hold [lock]. */
    private fun register(gateway: GnssExtrasGateway, fullTracking: Boolean) {
        val mine = ++session
        val h = try {
            gateway.startMeasurements(fullTracking) { onEvent(mine, it) }
        } catch (e: SecurityException) {
            _state.update { it.copy(running = false, message = "Location permission is needed for raw measurements") }
            log("GNSS measurements refused: $e")
            return
        } catch (e: RuntimeException) {
            _state.update { it.copy(running = false, message = "Raw measurements failed: ${e.message ?: e.javaClass.simpleName}") }
            log("GNSS measurements failed: $e")
            return
        }
        if (h == null) {
            _state.update { it.copy(running = false, supported = false, message = UNSUPPORTED) }
            log("GNSS measurements not supported by this phone")
            return
        }
        handle = h
        _state.update { it.copy(running = true, supported = true, message = null) }
        log("GNSS measurements started (full tracking ${if (fullTracking) "requested" else "off"})")
    }

    private fun onEvent(mine: Int, e: GnssMeasurementEvent) = synchronized(lock) {
        if (mine != session) return
        val now = nowNs()
        recentNs.addLast(now)
        while (recentNs.isNotEmpty() && now - recentNs.first() > RATE_WINDOW_NS) recentNs.removeFirst()
        _state.update {
            it.copy(latest = e, events = it.events + 1, eventsPerSecond = recentNs.size / (RATE_WINDOW_NS / 1e9))
        }
    }

    fun setFullTracking(on: Boolean) = synchronized(lock) {
        if (_state.value.fullTrackingRequested == on) return
        _state.update { it.copy(fullTrackingRequested = on) }
        val g = gateway
        if (handle != null && g != null) {
            closeLocked()
            this.gateway = g
            register(g, on)
        }
    }

    /** Stops and resets full tracking to off (owner decision: the switch does not survive leaving the page). */
    fun stop() = synchronized(lock) {
        val had = handle != null
        closeLocked()
        recentNs.clear()
        _state.update { it.copy(running = false, fullTrackingRequested = false, eventsPerSecond = null) }
        if (had) log("GNSS measurements stopped (${_state.value.events} events)")
    }

    /** Forget the data (real/demo switch). */
    fun clear() = synchronized(lock) {
        _state.update { GnssMeasurementUiState(fullTrackingRequested = it.fullTrackingRequested, running = it.running, supported = it.supported) }
    }

    /** Must hold [lock]. */
    private fun closeLocked() {
        session++
        handle?.let { runCatching { it.close() } }
        handle = null
        gateway = null
    }

    companion object {
        const val RATE_WINDOW_NS = 5_000_000_000L
        const val UNSUPPORTED = "This phone does not give raw GNSS measurements"
    }
}
