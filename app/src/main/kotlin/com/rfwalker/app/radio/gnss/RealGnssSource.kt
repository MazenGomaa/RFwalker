package com.rfwalker.app.radio.gnss

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.GnssEngineInfo
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.source.BaseRadioSource
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Real GNSS source (06-gnss.md).
 *
 * - Registers the satellite status callback plus a 1 s GPS location request while at least one owner holds it, and
 *   removes both **at once** when the last owner leaves (no linger: GNSS is the battery cost, and Phase 3 acceptance
 *   checks the location indicator).
 * - One batch per satellite status callback: every signal, the latest fix (if any) and a [GnssEngineInfo]. A fix
 *   that arrives while no status came for [fixOnlyEmitMs] is sent with the last satellite list as well.
 * - A 1 s tick re-checks permission / location / GPS so the screen shows the right state and registration happens
 *   as soon as it becomes possible.
 */
class RealGnssSource(
    private val gateway: GnssGateway,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    private val tickMs: Long = 1_000L,
    private val fixOnlyEmitMs: Long = 1_500L,
) : BaseRadioSource<GnssReading>(SourceId.GNSS) {

    private sealed interface Msg {
        data object Tick : Msg
        data class Sats(val sats: List<GnssSatReading>) : Msg
        data class Fix(val fix: GnssFixReading) : Msg
        data class Engine(val running: Boolean) : Msg
        data class FirstFix(val ttffMs: Int) : Msg
    }

    private val lock = Any()
    private var active = false
    private var handle: AutoCloseable? = null
    private var inbox = Channel<Msg>(Channel.UNLIMITED)
    private var job: Job? = null

    // State below is only touched by the source coroutine.
    private var lastSats: List<GnssSatReading> = emptyList()
    private var lastFix: GnssFixReading? = null
    private var engineRunning: Boolean? = null
    private var ttffMs: Int? = null
    private var statusCallbacks = 0L
    private var fixes = 0L
    private var lastStatusEmitNs: Long? = null

    /** True while the platform registration is in place (for tests and the debug log). */
    val isRegistered: Boolean get() = synchronized(lock) { handle != null }

    override fun onStarted() {
        val box = Channel<Msg>(Channel.UNLIMITED)
        synchronized(lock) {
            active = true
            inbox = box
        }
        lastSats = emptyList(); lastFix = null; engineRunning = null; ttffMs = null
        statusCallbacks = 0; fixes = 0; lastStatusEmitNs = null
        job = scope.launch {
            val ticker = launch {
                while (isActive) {
                    box.trySend(Msg.Tick)
                    delay(tickMs)
                }
            }
            try {
                for (msg in box) handle(msg, box)
            } finally {
                ticker.cancel()
            }
        }
    }

    override fun onStopped() {
        val closing = synchronized(lock) {
            active = false
            inbox.close()
            handle.also { handle = null }
        }
        closing?.runCatching { close() }
        job?.cancel()
        job = null
        if (closing != null) log("GNSS stopped: location request and status callback removed ($statusCallbacks status updates, $fixes fixes)")
    }

    private fun handle(msg: Msg, box: Channel<Msg>) {
        when (msg) {
            Msg.Tick -> {
                updateStatus()
                if (canRun()) register(box)
            }
            is Msg.Sats -> {
                lastSats = msg.sats
                statusCallbacks++
                emitNow(statusEmit = true)
            }
            is Msg.Fix -> {
                lastFix = msg.fix
                fixes++
                val last = lastStatusEmitNs
                if (last == null || time.elapsedNs() - last >= fixOnlyEmitMs * 1_000_000L) emitNow(statusEmit = false)
            }
            is Msg.Engine -> {
                if (engineRunning != msg.running) log("GNSS engine ${if (msg.running) "started" else "stopped"}")
                engineRunning = msg.running
            }
            is Msg.FirstFix -> {
                ttffMs = msg.ttffMs
                log("GNSS first fix after ${msg.ttffMs} ms")
            }
        }
    }

    private fun canRun() = gateway.missingPermissions().isEmpty() && gateway.hasGps() && gateway.isLocationEnabled()

    private fun updateStatus() {
        val missing = gateway.missingPermissions()
        setStatus(
            when {
                missing.isNotEmpty() -> SourceStatus.MissingPermission(missing)
                !gateway.hasGps() -> SourceStatus.Disabled(DisabledReason.NOT_SUPPORTED)
                !gateway.isLocationEnabled() -> SourceStatus.Disabled(DisabledReason.LOCATION_OFF)
                else -> SourceStatus.Running
            },
        )
    }

    private fun register(box: Channel<Msg>) {
        synchronized(lock) {
            if (!active || handle != null || box !== inbox) return
            handle = try {
                gateway.start(object : GnssListener {
                    override fun onSatellites(sats: List<GnssSatReading>) { box.trySend(Msg.Sats(sats)) }
                    override fun onFix(fix: GnssFixReading) { box.trySend(Msg.Fix(fix)) }
                    override fun onEngine(running: Boolean) { box.trySend(Msg.Engine(running)) }
                    override fun onFirstFix(ttffMs: Int) { box.trySend(Msg.FirstFix(ttffMs)) }
                })
            } catch (e: SecurityException) {
                setStatus(SourceStatus.MissingPermission(gateway.missingPermissions()))
                logFailure("GNSS registration refused: $e")
                return
            } catch (e: RuntimeException) {
                setStatus(SourceStatus.Error("GNSS registration failed: ${e.message ?: e.javaClass.simpleName}"))
                logFailure("GNSS registration failed: $e")
                return
            }
        }
        lastFailure = null
        log("GNSS started: status callback + GPS location request every 1 s")
    }

    /** The tick retries once a second; the same failure is logged once, not every second. */
    private var lastFailure: String? = null
    private fun logFailure(text: String) {
        if (text != lastFailure) log(text)
        lastFailure = text
    }

    private fun emitNow(statusEmit: Boolean) {
        val now = time.elapsedNs()
        if (statusEmit) lastStatusEmitNs = now
        val items: List<GnssReading> =
            lastSats + listOfNotNull(lastFix) + GnssEngineInfo(engineRunning, ttffMs, statusCallbacks)
        emit(ReadingBatch(now, time.wallMs(), items, measuredElapsedNs = if (statusEmit) null else lastFix?.fixElapsedNs))
    }
}
