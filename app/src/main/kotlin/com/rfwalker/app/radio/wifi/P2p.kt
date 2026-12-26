package com.rfwalker.app.radio.wifi

import com.rfwalker.core.model.P2pPeer
import com.rfwalker.core.wifi.P2pPeerTable
import com.rfwalker.core.wifi.P2pSeen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Discovery state changes reported by the platform. */
sealed interface P2pEvent {
    data object Started : P2pEvent
    data object Stopped : P2pEvent
    data class Failed(val message: String) : P2pEvent
}

/** `WifiP2pManager` behind an interface with plain types. The real one is [AndroidP2pGateway]. */
interface P2pGateway {
    fun isSupported(): Boolean
    /** The system Location switch. With it off the platform refuses discovery with only "internal error". */
    fun isLocationOn(): Boolean
    /**
     * Starts peer discovery. [onPeers] gets the platform's full peer list on every change; [onEvent] the discovery
     * state. Callbacks may come on any thread. Closing the handle stops discovery and releases the channel.
     */
    fun discover(onPeers: (List<P2pPeer>) -> Unit, onEvent: (P2pEvent) -> Unit): AutoCloseable
}

data class P2pUiState(
    val scanning: Boolean = false,
    val supported: Boolean? = null,
    val message: String? = null,
    val peers: List<P2pSeen> = emptyList(),
    /** Elapsed realtime (ns) when the current scan ends by itself; null when not scanning. */
    val scanEndsAtNs: Long? = null,
)

/**
 * Wi-Fi Direct discovery on demand: the "Scan" button starts it, it stops by itself after [SCAN_MS], when the
 * platform ends it, on failure, or when the screen closes ([stop]). Peers stay listed after the scan ends.
 */
class P2pController(
    private val scope: CoroutineScope,
    private val nowNs: () -> Long,
    private val wallMs: () -> Long,
) {
    private val _state = MutableStateFlow(P2pUiState())
    val state: StateFlow<P2pUiState> = _state.asStateFlow()
    private val table = P2pPeerTable()
    private val lock = Any()
    private var handle: AutoCloseable? = null
    private var timer: Job? = null
    private var session = 0

    fun scan(gateway: P2pGateway) {
        synchronized(lock) {
            if (handle != null) return
            if (!gateway.isSupported()) {
                _state.update { it.copy(supported = false, scanning = false, message = UNSUPPORTED) }
                return
            }
            if (!gateway.isLocationOn()) {
                _state.update { it.copy(supported = true, scanning = false, message = LOCATION_OFF) }
                return
            }
            val mine = ++session
            _state.update { it.copy(supported = true, scanning = true, message = null, scanEndsAtNs = nowNs() + SCAN_MS * 1_000_000) }
            val h = gateway.discover(
                onPeers = { peers -> onPeers(mine, peers) },
                onEvent = { e -> onEvent(mine, e) },
            )
            // A failure reported during discover() already ended this session: release and stop here.
            if (mine != session) { runCatching { h.close() }; return }
            handle = h
            timer = scope.launch { delay(SCAN_MS); stop() }
        }
    }

    private fun onPeers(mine: Int, peers: List<P2pPeer>) = synchronized(lock) {
        if (mine != session) return
        table.update(peers, nowNs(), wallMs())
        _state.update { it.copy(peers = table.entries()) }
    }

    // The gateway drops the sticky DISCOVERY_CHANGED replayed on register, so every Stopped here is real.
    private fun onEvent(mine: Int, e: P2pEvent) {
        synchronized(lock) { if (mine != session) return }
        when (e) {
            P2pEvent.Started -> Unit
            P2pEvent.Stopped -> stop()
            is P2pEvent.Failed -> { stop(); _state.update { it.copy(message = e.message) } }
        }
    }

    fun stop() {
        val h: AutoCloseable?
        synchronized(lock) {
            h = handle; handle = null
            timer?.cancel(); timer = null
            session++
        }
        h?.let { runCatching { it.close() } }
        _state.update { it.copy(scanning = false, scanEndsAtNs = null) }
    }

    fun clear() {
        synchronized(lock) { table.clear() }
        _state.update { it.copy(peers = emptyList(), message = null) }
    }

    companion object {
        const val SCAN_MS = 120_000L
        const val UNSUPPORTED = "This phone has no Wi-Fi Direct"
        const val LOCATION_OFF = "Turn Location on: Wi-Fi Direct needs it to find devices"
    }
}
