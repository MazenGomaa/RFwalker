package com.rfwalker.app.radio.ble

import com.rfwalker.core.format.Plural
import com.rfwalker.core.model.ClassicDeviceReading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Scan classic": one `startDiscovery` per tap, never automatic, never twice at once (05-bluetooth.md). Results go to
 * [onFound]; the platform ends the inquiry by itself after about 12 s. [stop] cancels it (screen left or timeout).
 * Late callbacks of an older run are dropped by the session counter.
 */
class ClassicScanController(
    private val nowNs: () -> Long,
    /** True while a recording runs: Classic discovery disturbs BLE and Wi-Fi, so it never runs then. */
    private val blocked: () -> Boolean = { false },
    private val log: (String) -> Unit = {},
) {
    data class Ui(
        val running: Boolean = false,
        val found: Int = 0,
        val startedNs: Long? = null,
        val finishedNs: Long? = null,
        val message: String? = null,
    )

    private val _state = MutableStateFlow(Ui())
    val state: StateFlow<Ui> = _state.asStateFlow()
    private val lock = Any()
    private var handle: AutoCloseable? = null
    private var session = 0

    fun start(gateway: ClassicGateway, onFound: (ClassicDeviceReading) -> Unit) {
        if (blocked()) {
            _state.value = Ui(message = "Not while recording")
            return
        }
        val my = synchronized(lock) {
            if (handle != null) return
            ++session
        }
        _state.value = Ui(running = true, startedNs = nowNs())
        val h = try {
            gateway.startDiscovery(object : ClassicListener {
                override fun onFound(device: ClassicDeviceReading) {
                    if (synchronized(lock) { my != session }) return
                    _state.value = _state.value.copy(found = _state.value.found + 1)
                    onFound(device)
                }
                override fun onFinished() = finish(my, "finished")
            })
        } catch (e: SecurityException) {
            _state.value = Ui(message = "Classic scan refused: missing permission"); log("Classic scan refused: $e"); return
        } catch (e: RuntimeException) {
            _state.value = Ui(message = "Classic scan could not start: ${e.message ?: e.javaClass.simpleName}"); log("Classic scan failed: $e"); return
        }
        val stale = synchronized(lock) { if (my != session || !_state.value.running) true else { handle = h; false } }
        if (stale) runCatching { h.close() } else log("Classic scan started")
    }

    fun stop() {
        val (h, my) = synchronized(lock) { handle.also { handle = null } to session }
        if (h != null) { runCatching { h.close() }; finish(my, "cancelled") }
    }

    private fun finish(my: Int, how: String) {
        val h = synchronized(lock) {
            if (my != session) return
            session++
            handle.also { handle = null }
        }
        h?.runCatching { close() }
        val s = _state.value
        _state.value = s.copy(running = false, finishedNs = nowNs())
        log("Classic scan $how: ${Plural.of(s.found, "device")}")
    }
}
