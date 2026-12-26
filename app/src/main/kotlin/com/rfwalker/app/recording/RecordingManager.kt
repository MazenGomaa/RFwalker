package com.rfwalker.app.recording

import com.rfwalker.core.ble.BleScanPlan
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.data.MetricStatEntity
import com.rfwalker.app.radio.SourceRates
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.EndReason
import com.rfwalker.core.survey.EventType
import com.rfwalker.core.survey.SessionKind
import com.rfwalker.core.survey.TIMED_LENGTH_MAX_S
import com.rfwalker.core.survey.coerceTimedLengthS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Settings and phone facts the manager needs; Android-backed in the app, a fake in JVM tests. */
interface RecordingEnv {
    /** Saves the pre-check defaults for next time (sources; TIMED length when given). */
    suspend fun rememberChoice(sources: Set<SourceId>, timedLengthS: Int?, lowPower: Boolean)
    /** The session's settings snapshot (demo, lowPower, storeGnssPosition, cellOffsetsDb, watchedSsids, …). */
    suspend fun snapshotJson(lowPower: Boolean): String
    suspend fun watchedSsids(): Set<String>
    /** Starred BLE devices: address (upper case) → name when starred. */
    suspend fun starredBle(): Map<String, String?>
    suspend fun storeGnssPosition(): Boolean
    /** SIM1 / SIM2 operator names as last seen (null when unknown). */
    fun simOperators(): Pair<String?, String?>
}

data class StartRequest(
    val kind: SessionKind,
    val name: String,
    val lengthS: Int?,
    val sources: Set<SourceId>,
    val lowPower: Boolean,
)

/** The recording state, for screens that only read it (the session screen; a fake in JVM tests). */
interface RecordingStatus {
    val state: StateFlow<RecordingState>
}

sealed interface RecordingState {
    data object Idle : RecordingState

    data class Active(
        val sessionId: Long,
        val kind: SessionKind,
        val name: String,
        val lowPower: Boolean,
        val startWallMs: Long,
        val lengthS: Int?,
        val remainingS: Int?,
        val paused: Boolean,
        val markers: List<MarkerEntity>,
        val live: RecorderLive,
        val sources: Set<SourceId>,
        /** Starred addresses the BLE scan is limited to right now (screen off or low power), null when unfiltered. */
        val bleFilteredTo: Int? = null,
    ) : RecordingState

    data class Finished(
        val sessionId: Long,
        val name: String,
        val kind: SessionKind,
        val reason: EndReason,
        val stats: List<MetricStatEntity>,
        val lengthS: Int?,
        val sources: Set<SourceId>,
        val lowPower: Boolean,
        val activeS: Long,
    ) : RecordingState
}

/**
 * One recording at a time, for the whole app (the foreground service, the notification and the screens all talk to
 * this). Owns the [Recorder], the TIMED countdown and the low-power rate switch. A TIMED session has no pause.
 */
class RecordingManager(
    private val store: SessionStore,
    private val newRecorder: () -> Recorder,
    private val env: RecordingEnv,
    private val rates: SourceRates,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    /** Sources this app run may record (capability gate, demo applied); a cut source is dropped from every request. */
    private val allowedSources: () -> Set<SourceId> = { SourceId.entries.toSet() },
    /** Applies a BLE address filter to the scan (null = unfiltered); the registry's BLE sources in the app. */
    private val applyBleFilter: (Set<String>?) -> Unit = {},
) : RecordingStatus {
    private val _state = MutableStateFlow<RecordingState>(RecordingState.Idle)
    override val state: StateFlow<RecordingState> = _state.asStateFlow()

    val isRecording: Boolean get() = _state.value is RecordingState.Active

    private val lifecycleMutex = Mutex()
    private var recorder: Recorder? = null
    private var jobs: List<Job> = emptyList()
    private var markerCount = 0
    private var ending = false

    /** Screen state from the recording service (screen on until it says otherwise). */
    @Volatile private var screenOn = true
    /** The BLE filter this manager applied (null = unfiltered). */
    private var appliedFilter: Set<String>? = null

    /** What the running session records (sources held, targets); null when nothing is recording. */
    @Volatile var currentConfig: RecorderConfig? = null; private set

    /** Starts a session; refused while one is recording. Returns the session ID. */
    suspend fun start(req: StartRequest): Long = lifecycleMutex.withLock {
        check(_state.value !is RecordingState.Active) { "a recording is already running" }
        val length = req.lengthS?.let(::coerceTimedLengthS)?.takeIf { req.kind == SessionKind.TIMED }
        val (sim1, sim2) = env.simOperators()
        val sources = req.sources intersect allowedSources()
        val id = store.create(
            req.name, req.kind, length, req.lowPower, sources, sim1, sim2, env.snapshotJson(req.lowPower),
        )
        // The owner's own pick is remembered, so a source turned back on in Phone capabilities returns next time.
        env.rememberChoice(req.sources, length, req.lowPower)
        rates.setLowPower(req.lowPower)
        // The stars at start are this session's BLE targets; a star added while recording applies to the next one.
        val stars = env.starredBle().keys
        // Low-power never holds GNSS, and holds Bluetooth only for starred devices (the scan is then filtered to them).
        val held = when {
            !req.lowPower -> sources
            stars.isEmpty() -> sources - setOf(SourceId.GNSS, SourceId.BLE)
            else -> sources - SourceId.GNSS
        }
        val cfg = RecorderConfig(id, held, env.watchedSsids(), stars, env.storeGnssPosition())
        val r = newRecorder()
        r.start(cfg)
        recorder = r
        currentConfig = cfg
        markerCount = 0
        ending = false
        _state.value = RecordingState.Active(
            sessionId = id, kind = req.kind, name = req.name, lowPower = req.lowPower, startWallMs = time.wallMs(),
            lengthS = length, remainingS = length, paused = false, markers = emptyList(), live = r.live.value,
            sources = sources,
        )
        updateBleFilter()
        jobs = listOf(
            scope.launch { store.markers(id).collect { m -> updateActive { it.copy(markers = m) } } },
            scope.launch {
                while (isActive) {
                    tick(r)
                    delay(TICK_MS)
                }
            },
        )
        id
    }

    private fun tick(r: Recorder) {
        val a = _state.value as? RecordingState.Active ?: return
        val activeNs = r.activeNs()
        val remaining = a.lengthS?.let { len -> ((len * NS_PER_S - activeNs + NS_PER_S - 1) / NS_PER_S).toInt().coerceAtLeast(0) }
        updateActive { it.copy(live = r.live.value.copy(activeNs = activeNs), remainingS = remaining) }
        if (remaining == 0) finish(EndReason.TIMED_DONE)
    }

    private inline fun updateActive(crossinline f: (RecordingState.Active) -> RecordingState.Active) =
        _state.update { s -> if (s is RecordingState.Active) f(s) else s }

    fun pause() {
        val a = _state.value as? RecordingState.Active ?: return
        if (a.kind == SessionKind.TIMED || a.paused) return
        recorder?.pause()
        updateActive { it.copy(paused = true) }
    }

    fun resume() {
        val a = _state.value as? RecordingState.Active ?: return
        if (a.kind == SessionKind.TIMED || !a.paused) return
        recorder?.resume()
        updateActive { it.copy(paused = false) }
        updateBleFilter()
    }

    /** A numbered marker timed now (allowed while paused). Returns its number, or 0 when nothing is recording. */
    suspend fun mark(note: String? = null): Int {
        val a = _state.value as? RecordingState.Active ?: return 0
        val n = synchronized(this) { ++markerCount }
        store.addMarker(a.sessionId, n, time.elapsedNs(), time.wallMs(), note?.trim()?.takeIf { it.isNotEmpty() })
        return n
    }

    fun setMarkerNote(number: Int, note: String) {
        val a = _state.value as? RecordingState.Active ?: return
        scope.launch { store.setMarkerNote(a.sessionId, number, note.trim().takeIf { it.isNotEmpty() }) }
    }

    /** TIMED: +15 s, never beyond 120 s in total. */
    fun extendTimed() = updateActive { a ->
        if (a.kind != SessionKind.TIMED || a.lengthS == null) a
        else {
            val len = minOf(a.lengthS + EXTEND_S, TIMED_LENGTH_MAX_S)
            a.copy(lengthS = len, remainingS = a.remainingS?.plus(len - a.lengthS))
        }
    }

    fun stop() = finish(EndReason.STOPPED)

    /** TIMED only: ends the recording and keeps nothing. */
    fun cancel() {
        val a = _state.value as? RecordingState.Active ?: return
        if (a.kind != SessionKind.TIMED) return
        scope.launch {
            lifecycleMutex.withLock {
                if (_state.value !is RecordingState.Active || ending) return@withLock
                ending = true
                teardown()
                store.cancel(a.sessionId)
                _state.value = RecordingState.Idle
            }
        }
    }

    fun dismissResult() = _state.update { if (it is RecordingState.Finished) RecordingState.Idle else it }

    /** Faster while open, pressed or left on a radio screen during a low-power recording. */
    fun fastWhileOpen(id: SourceId, on: Boolean) {
        val a = _state.value as? RecordingState.Active ?: return
        if (!a.lowPower || (id in rates.fastWhileOpen.value) == on) return
        rates.setFast(id, on)
        recorder?.event(EventType.RATE_CHANGE, JsonText.obj("source" to id.name, "fast" to on))
    }

    /** Always run in its own coroutine (never the ticker's, which [teardown] cancels). Ends once. */
    private fun finish(reason: EndReason) {
        scope.launch {
            lifecycleMutex.withLock {
                val a = _state.value as? RecordingState.Active ?: return@withLock
                if (ending) return@withLock
                ending = true
                val activeNs = recorder?.activeNs() ?: 0L
                teardown()
                val stats = store.finish(a.sessionId, reason, time.wallMs(), time.elapsedNs())
                _state.value = RecordingState.Finished(
                    a.sessionId, a.name, a.kind, reason, stats, a.lengthS, a.sources, a.lowPower, activeNs / NS_PER_S,
                )
            }
        }
    }

    /** Stops the ticker and marker collection, the recorder, and low-power. */
    /** The recording service reports the screen turning off or on. */
    fun setScreenOn(on: Boolean) {
        if (screenOn == on) return
        screenOn = on
        updateBleFilter()
        val a = _state.value as? RecordingState.Active ?: return
        val cfg = currentConfig ?: return
        if (!on && !a.paused && SourceId.BLE in cfg.sources && cfg.bleTargets.isEmpty()) {
            // Without starred devices the scan stays unfiltered and Android may pause it while the screen is off.
            recorder?.event(EventType.BLE_FILTER, JsonText.obj("addresses" to null, "screenOffLimited" to true))
        }
    }

    /**
     * Puts the BLE scan filter in line with [BleScanPlan]: starred devices only while the screen is off or in low
     * power. Never changed while paused (resume re-applies). Each change is a `ble_filter` event.
     */
    private fun updateBleFilter() = synchronized(this) {
        val a = _state.value as? RecordingState.Active ?: return
        if (a.paused) return
        val cfg = currentConfig ?: return
        val wanted = if (SourceId.BLE in cfg.sources) BleScanPlan.filter(true, screenOn, a.lowPower, cfg.bleTargets) else null
        if (wanted == appliedFilter) return
        appliedFilter = wanted
        applyBleFilter(wanted)
        recorder?.event(EventType.BLE_FILTER, JsonText.obj("addresses" to wanted?.size, "screenOn" to screenOn))
        updateActive { it.copy(bleFilteredTo = wanted?.size) }
    }

    private suspend fun teardown() {
        synchronized(this) {
            if (appliedFilter != null) applyBleFilter(null)
            appliedFilter = null
        }
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        recorder?.stop()
        recorder = null
        currentConfig = null
        rates.setLowPower(false)
    }

    companion object {
        const val TICK_MS = 1_000L
        const val EXTEND_S = 15
        private const val NS_PER_S = 1_000_000_000L
    }
}
