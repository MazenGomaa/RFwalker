package com.rfwalker.app.radio.wifi

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkLost
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.BaseRadioSource
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.wifi.RoamEvent
import com.rfwalker.core.wifi.ScanBudget
import com.rfwalker.core.wifi.ScanDecision
import com.rfwalker.core.wifi.WifiRoam
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Real Wi-Fi source (04-wifi.md).
 *
 * - Scans: `startScan()` only when [ScanBudget] allows, at most one per [scanIntervalMs]. Results come from the
 *   scan-results broadcast, so scans started by the system or other apps are used as well.
 * - Connected link: read once a second (not scan-throttled), and on every capability change (at most ~1 per second).
 * - Batches contain either scan APs or one link reading; [WifiLinkLost] is sent once when the link goes away.
 * - All events go into one channel and one coroutine handles them, so state needs no locks.
 */
class RealWifiSource(
    private val gateway: WifiGateway,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private val scanIntervalMs: () -> Long = { 5_000L },
    /** Read on every tick (low-power recording: 5 s). */
    private val linkIntervalMs: () -> Long = { 1_000L },
    private val log: (String) -> Unit = {},
    private val budget: ScanBudget = ScanBudget(),
    /** "Throttling is off" as saved by an earlier run (null while the saved value is still loading). */
    private val savedThrottlingOff: () -> Boolean? = { null },
    /** Called when the finding changes, so the next run can start from it. */
    private val saveThrottlingOff: (Boolean) -> Unit = {},
    /** False during a low-power recording: the app starts no scans (broadcasts from other apps are still used). */
    private val scansAllowed: () -> Boolean = { true },
) : BaseRadioSource<WifiReading>(SourceId.WIFI) {

    private var savedHintApplied = false
    private var platformThrottle: Boolean? = null
    private var lastThrottleReadMs: Long? = null

    private sealed interface Msg {
        data object Tick : Msg
        data class ScanBroadcast(val updated: Boolean) : Msg
        data object LinkChanged : Msg
    }

    private val _roams = MutableSharedFlow<RoamEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val roams: SharedFlow<RoamEvent> = _roams.asSharedFlow()

    private var inbox = Channel<Msg>(Channel.UNLIMITED)
    private var job: Job? = null
    private var scanHandle: AutoCloseable? = null
    private var linkHandle: AutoCloseable? = null
    private var lastScanRequestMs: Long? = null
    private var lastLink: WifiLinkReading? = null
    private var lastLinkEmitNs: Long? = null
    private var scansRequested = 0
    private var scansRefused = 0

    private fun nowMs() = time.elapsedNs() / 1_000_000L

    override fun onStarted() {
        inbox = Channel(Channel.UNLIMITED)
        val box = inbox
        // The budget is kept across restarts: leaving and re-entering the tab must not lose the throttle detection.
        job = scope.launch {
            val ticker = launch {
                while (isActive) {
                    box.trySend(Msg.Tick)
                    delay(linkIntervalMs())
                }
            }
            registerObservers()
            box.trySend(Msg.ScanBroadcast(updated = true)) // show the platform's cached list right away
            try {
                for (msg in box) handle(msg)
            } finally {
                ticker.cancel()
            }
        }
    }

    private fun registerObservers() {
        if (gateway.missingPermissions().isNotEmpty()) return
        val box = inbox
        scanHandle = runCatching { gateway.observeScanResults { box.trySend(Msg.ScanBroadcast(it)) } }
            .onFailure { log("observeScanResults failed: $it") }.getOrNull()
        linkHandle = runCatching { gateway.observeLink { box.trySend(Msg.LinkChanged) } }
            .onFailure { log("observeLink failed: $it") }.getOrNull()
    }

    override fun onStopped() {
        job?.cancel()
        job = null
        inbox.close()
        scanHandle?.runCatching { close() }
        linkHandle?.runCatching { close() }
        scanHandle = null
        linkHandle = null
        lastThrottleReadMs = null // read again on the next start
        lastScanRequestMs = null
        lastLink = null
        lastLinkEmitNs = null
        log("Wi-Fi source stopped: $scansRequested scan requests, $scansRefused refused")
        scansRequested = 0
        scansRefused = 0
    }

    private fun handle(msg: Msg) {
        when (msg) {
            Msg.Tick -> {
                if (scanHandle == null && linkHandle == null) registerObservers() // permission granted later
                // The real switch (isScanThrottleEnabled, API 30) replaces the probing guess whenever it can be read.
                // Read about once a minute: the user may flip the developer switch while the app runs.
                val nowRead = nowMs()
                if (lastThrottleReadMs.let { it == null || nowRead - it >= 60_000 }) {
                    lastThrottleReadMs = nowRead
                    gateway.scanThrottleEnabled()?.let { on ->
                        if (on != platformThrottle) log("Wi-Fi scan throttling reported by Android: ${if (on) "on" else "off"}")
                        platformThrottle = on
                        budget.platformReports(on)
                    }
                }
                if (!savedHintApplied && platformThrottle == null) {
                    savedThrottlingOff()?.let { off ->
                        savedHintApplied = true
                        if (off) {
                            budget.restoreThrottlingOff()
                            log("Wi-Fi throttling off (saved from an earlier run), throttlingOff=${budget.throttlingOff}")
                        }
                    }
                }
                updateStatus()
                if (canUseWifi()) {
                    maybeScan()
                    readLink(force = true)
                    updateStatus()
                }
            }
            is Msg.ScanBroadcast -> if (msg.updated && canUseWifi()) publishScan()
            Msg.LinkChanged -> if (canUseWifi()) readLink(force = false)
        }
    }

    private fun canUseWifi() =
        gateway.missingPermissions().isEmpty() && gateway.isLocationEnabled() && gateway.isWifiEnabled()

    private fun updateStatus() {
        val missing = gateway.missingPermissions()
        val now = nowMs()
        setStatus(
            when {
                missing.isNotEmpty() -> SourceStatus.MissingPermission(missing)
                !gateway.isLocationEnabled() -> SourceStatus.Disabled(DisabledReason.LOCATION_OFF)
                !gateway.isWifiEnabled() -> SourceStatus.Disabled(DisabledReason.RADIO_OFF)
                budget.isThrottled(now) -> SourceStatus.Throttled(budget.nextAllowedAtMs(now))
                else -> SourceStatus.Running
            },
        )
    }

    private fun maybeScan() {
        if (!scansAllowed()) return
        val now = nowMs()
        val last = lastScanRequestMs
        if (last != null && now - last < scanIntervalMs()) return
        when (val d = budget.decide(now)) {
            is ScanDecision.Wait -> Unit
            is ScanDecision.Go -> {
                lastScanRequestMs = now
                val accepted = try {
                    gateway.startScan()
                } catch (e: SecurityException) {
                    setStatus(SourceStatus.MissingPermission(gateway.missingPermissions()))
                    log("startScan refused: $e")
                    return
                }
                scansRequested++
                if (!accepted) scansRefused++
                val wasOff = budget.throttlingOff
                budget.report(now, accepted, d.probe)
                if (d.probe || wasOff != budget.throttlingOff || !accepted) {
                    log("startScan accepted=$accepted probe=${d.probe} throttlingOff=${budget.throttlingOff}")
                }
                if (wasOff != budget.throttlingOff) saveThrottlingOff(budget.throttlingOff)
            }
        }
    }

    private fun publishScan() {
        val aps = try {
            gateway.scanResults()
        } catch (e: SecurityException) {
            setStatus(SourceStatus.MissingPermission(gateway.missingPermissions()))
            return
        }
        val measuredNs = aps.mapNotNull { it.scanTimestampUs }.maxOrNull()?.let { it * 1_000L }
        emit(ReadingBatch(time.elapsedNs(), time.wallMs(), aps, measuredElapsedNs = measuredNs))
    }

    private fun readLink(force: Boolean) {
        val nowNs = time.elapsedNs()
        val lastEmit = lastLinkEmitNs
        // Callback bursts are folded into about one reading per second; the 1 Hz tick always reads.
        if (!force && lastEmit != null && nowNs - lastEmit < linkIntervalMs() * 900_000L) return
        val link = try {
            gateway.currentLink()
        } catch (e: SecurityException) {
            null
        }
        val prev = lastLink
        WifiRoam.detect(prev, link)?.let {
            log("Roam on ${it.ssid}: ${it.fromBssid} -> ${it.toBssid} (${it.rssiDbm} dBm)")
            _roams.tryEmit(it)
        }
        lastLink = link
        if (link != null) {
            lastLinkEmitNs = nowNs
            emit(ReadingBatch<WifiReading>(nowNs, time.wallMs(), listOf(link)))
        } else if (prev != null) {
            lastLinkEmitNs = nowNs
            emit(ReadingBatch<WifiReading>(nowNs, time.wallMs(), listOf(WifiLinkLost)))
        }
    }
}
