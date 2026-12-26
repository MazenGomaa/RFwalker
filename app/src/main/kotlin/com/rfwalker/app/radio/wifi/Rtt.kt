package com.rfwalker.app.radio.wifi

import com.rfwalker.core.model.RttResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What one ranging request gave: results (one per AP asked, any status) or a failure of the whole request. */
sealed interface RttOutcome {
    data class Results(val results: List<RttResult>) : RttOutcome
    data class Failed(val message: String) : RttOutcome
}

/** `WifiRttManager` behind an interface with plain types. The real one is [AndroidRttGateway]. */
interface RttGateway {
    /** The phone has the RTT feature and `WifiRttManager.isAvailable()` is true right now. */
    fun isAvailable(): Boolean
    /** `RangingRequest.getMaxPeers()`. */
    fun maxPeers(): Int
    /** One ranging request to these APs (looked up in the platform's newest scan list). */
    suspend fun range(bssids: List<String>): RttOutcome
}

/** What the UI shows. [results] keeps the newest [RttController.HISTORY] results per BSSID, oldest first. */
data class RttUiState(
    val running: Boolean = false,
    val available: Boolean? = null,
    val message: String? = null,
    val results: Map<String, List<RttResult>> = emptyMap(),
)

/**
 * Runs Wi-Fi RTT only while the user has "Measure distance" on: one request, wait for its answer, then 1 s pause,
 * so the platform is never asked more than once per second. The target list is re-read each round (the scan
 * list changes), capped at the platform's max peers.
 */
class RttController(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(RttUiState())
    val state: StateFlow<RttUiState> = _state.asStateFlow()
    private var job: Job? = null

    fun start(gateway: RttGateway, targets: () -> List<String>) {
        if (job?.isActive == true) return
        if (!gateway.isAvailable()) {
            _state.update { it.copy(running = false, available = false, message = UNAVAILABLE) }
            return
        }
        _state.update { it.copy(running = true, available = true, message = null) }
        job = scope.launch {
            while (isActive) {
                val t = targets().take(gateway.maxPeers().coerceAtLeast(1))
                if (t.isEmpty()) {
                    _state.update { it.copy(message = NO_RESPONDERS) }
                } else {
                    val out = try {
                        withTimeoutOrNull(TIMEOUT_MS) { gateway.range(t) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RuntimeException) {
                        // A platform surprise (system server died, bad argument) must not crash the app.
                        RttOutcome.Failed("Ranging error: ${e.message ?: e.javaClass.simpleName}")
                    }
                    when (out) {
                        null -> _state.update { it.copy(message = "No answer from the platform within 5 s") }
                        is RttOutcome.Failed -> _state.update { it.copy(message = out.message) }
                        is RttOutcome.Results -> _state.update { s ->
                            val map = s.results.toMutableMap()
                            for (r in out.results) map[r.bssid] = ((map[r.bssid] ?: emptyList()) + r).takeLast(HISTORY)
                            s.copy(message = null, results = map)
                        }
                    }
                }
                delay(PERIOD_MS)
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        _state.update { it.copy(running = false) }
    }

    fun clear() { _state.update { RttUiState(running = it.running) } }

    companion object {
        const val HISTORY = 60
        const val PERIOD_MS = 1_000L
        const val TIMEOUT_MS = 5_000L
        const val NO_RESPONDERS = "No AP here supports RTT (802.11mc / 802.11az)"
        const val UNAVAILABLE = "Wi-Fi RTT is not available now (Wi-Fi off, location off, or not supported)"
    }
}
