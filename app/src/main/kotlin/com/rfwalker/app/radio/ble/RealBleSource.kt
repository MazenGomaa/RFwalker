package com.rfwalker.app.radio.ble

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.ble.BleRows
import com.rfwalker.core.ble.BleStartBudget
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BleScanInfo
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.source.BaseRadioSource
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Real BLE source (05-bluetooth.md).
 *
 * - One long-running unfiltered scan while held. When the last owner leaves, the scan **lingers [lingerMs]** before it
 *   stops, so switching tabs does not restart it (that is what keeps the start budget safe).
 * - Every `startScan` goes through [BleStartBudget] (5 per 30 s): the source never asks for a 6th. While the budget is
 *   used up the status is Throttled until the next start is allowed. A start that throws still counts.
 * - Planned restart after [restartMs] (Android downgrades unfiltered scans after about 30 min), only within budget.
 * - Adverts are buffered and sent once per [tickMs] as one batch (raw values, every advert) plus a [BleScanInfo].
 *   Nothing is emitted while lingering (no stale replay for the next screen).
 * - Bluetooth off, location off, no permission: a status, never fake values. A failed scan is retried on a later
 *   tick within budget; "scanning too frequently" (6) first waits [tooFrequentHoldMs].
 * - Platform calls happen outside the lock (startScan can wait up to 2 s for scanner registration).
 * - [setAddressFilter] limits the scan to some addresses (recording with the screen off, build 20). A change closes
 *   the running scan; the next tick starts the new one through the same budget, so toggling never makes a 6th start.
 */
class RealBleSource(
    private val gateway: BleGateway,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    private val tickMs: Long = 1_000L,
    private val lingerMs: Long = 15_000L,
    private val restartMs: Long = 25 * 60_000L,
    private val tooFrequentHoldMs: Long = 30_000L,
    val budget: BleStartBudget = BleStartBudget(),
) : BaseRadioSource<BtReading>(SourceId.BLE) {

    private val lock = Any()
    private var held = false
    private var lingerUntilNs: Long? = null
    private var handle: AutoCloseable? = null
    private var session = 0
    private var scanStartedNs: Long? = null
    private var lastFailureCode: Int? = null
    private var holdUntilNs = 0L
    private var extended: Boolean? = null
    private val buffer = ArrayList<BleAdvReading>()
    private var callbacks = 0
    private var job: Job? = null
    private var lastLogged: String? = null
    /** Wanted address filter (upper case), and the one the running scan was started with. */
    private var wantedFilter: Set<String>? = null
    private var runningFilter: Set<String>? = null

    val isScanning: Boolean get() = synchronized(lock) { handle != null }

    /** Limits the scan to [addresses] (null = unfiltered). Same filter again: nothing happens. */
    fun setAddressFilter(addresses: Set<String>?) {
        val wanted = addresses?.map { it.uppercase() }?.toSet()?.takeIf { it.isNotEmpty() }
        val closing: AutoCloseable?
        synchronized(lock) {
            if (wanted == wantedFilter) return
            wantedFilter = wanted
            if (handle == null || wanted == runningFilter) {
                closing = null
            } else {
                session++ // callbacks of the old scan are dropped from now on
                closing = handle; handle = null; scanStartedNs = null
            }
        }
        closing?.runCatching { close() }
        log(if (wanted == null) "BLE scan filter off (unfiltered scan)" else "BLE scan filter on: ${wanted.size} starred address(es)")
    }

    override fun onStarted() {
        synchronized(lock) {
            held = true
            if (lingerUntilNs != null && handle != null) log("BLE scan kept: a screen came back during the linger")
            lingerUntilNs = null
            // Callbacks during the linger were dropped (nobody held the source): the next batch counts only its own.
            callbacks = 0
            if (handle != null) setStatus(SourceStatus.Running)
            if (job == null) job = scope.launch { while (isActive && tick()) delay(tickMs) }
        }
    }

    override fun onStopped() {
        synchronized(lock) {
            held = false
            lingerUntilNs = time.elapsedNs() + lingerMs * 1_000_000L
            buffer.clear()
        }
    }

    /** One step; false when the linger ran out and everything is stopped. */
    private fun tick(): Boolean {
        val now = time.elapsedNs()
        val toClose = ArrayList<AutoCloseable>()
        var startSession = 0
        var batch: ReadingBatch<BtReading>? = null
        var keepGoing = true
        val logs = ArrayList<String>()
        synchronized(lock) {
            val linger = lingerUntilNs
            if (!held && linger != null && now >= linger) {
                handle?.let { toClose += it; logs += "BLE scan stopped after the ${lingerMs / 1000} s linger" }
                handle = null; scanStartedNs = null; lingerUntilNs = null; job = null
                buffer.clear()
                keepGoing = false
            } else {
                val problem = problemStatus()
                if (problem != null) {
                    if (held) setStatus(problem)
                    handle?.let { toClose += it; logs += "BLE scan stopped: $problem" }
                    handle = null; scanStartedNs = null
                } else {
                    var restarting = false
                    val started = scanStartedNs
                    val h = handle
                    if (h != null && started != null && now - started >= restartMs * 1_000_000L && budget.canStart(now)) {
                        toClose += h; handle = null; scanStartedNs = null; restarting = true
                        logs += "BLE scan: planned restart after ${restartMs / 60_000} min"
                    }
                    // Lingering without a scan (it failed or Bluetooth went off): do not start a new one for nobody.
                    if (handle == null && (held || restarting)) startSession = reserveStart(now)
                    if (handle != null && held) setStatus(SourceStatus.Running)
                }
                if (held) {
                    val adverts = buffer.toList()
                    buffer.clear()
                    val info = BleScanInfo(
                        scanning = handle != null, startsInWindow = budget.startsInWindow(now), totalStarts = budget.total,
                        scanStartedNs = scanStartedNs, lastFailureCode = lastFailureCode, extendedScan = extended,
                        advertsInBatch = callbacks, filteredTo = if (handle != null) runningFilter?.size else null,
                    )
                    callbacks = 0
                    batch = ReadingBatch(now, time.wallMs(), adverts + info)
                }
            }
        }
        toClose.forEach { runCatching { it.close() } }
        logs.forEach(log)
        if (startSession != 0) doStart(startSession, now)
        batch?.let { emit(it) }
        return keepGoing
    }

    private fun problemStatus(): SourceStatus? {
        val missing = gateway.missingPermissions()
        return when {
            missing.isNotEmpty() -> SourceStatus.MissingPermission(missing)
            !gateway.hasBle() -> SourceStatus.Disabled(DisabledReason.NOT_SUPPORTED)
            !gateway.isEnabled() -> SourceStatus.Disabled(DisabledReason.RADIO_OFF)
            !gateway.isLocationEnabled() -> SourceStatus.Disabled(DisabledReason.LOCATION_OFF)
            else -> null
        }
    }

    /** Under [lock]: takes one start from the budget and returns the new session, or 0 when not allowed now. */
    private fun reserveStart(now: Long): Int {
        if (now < holdUntilNs) {
            if (held) setStatus(SourceStatus.Throttled(holdUntilNs / 1_000_000L))
            return 0
        }
        if (!budget.canStart(now)) {
            if (held) setStatus(SourceStatus.Throttled(budget.nextAllowedNs(now) / 1_000_000L))
            logOnce("BLE scan start held back: ${budget.startsInWindow(now)} starts in the last 30 s (limit 5)")
            return 0
        }
        budget.record(now)
        return ++session
    }

    private fun doStart(mySession: Int, now: Long) {
        val ext = runCatching { gateway.extendedScanSupported() }.getOrDefault(false)
        val listener = object : BleScanListener {
            override fun onAdverts(adverts: List<BleAdvReading>) {
                synchronized(lock) {
                    if (mySession != session) return
                    if (held) { callbacks++; buffer.addAll(adverts) }
                }
            }
            override fun onFailed(code: Int) = failed(mySession, code)
        }
        val filter = synchronized(lock) { wantedFilter }
        val h = try {
            gateway.startScan(listener, filter)
        } catch (e: SecurityException) {
            synchronized(lock) { if (held) setStatus(SourceStatus.MissingPermission(gateway.missingPermissions())) }
            logOnce("BLE scan refused: $e")
            return
        } catch (e: RuntimeException) {
            synchronized(lock) { if (held) setStatus(SourceStatus.Error("BLE scan failed: ${e.message ?: e.javaClass.simpleName}")) }
            logOnce("BLE scan failed to start: $e")
            return
        }
        val stale = synchronized(lock) {
            if (mySession != session) true else {
                handle = h; scanStartedNs = now; extended = ext; lastLogged = null; runningFilter = filter
                if (held) setStatus(SourceStatus.Running)
                false
            }
        }
        if (stale) { runCatching { h.close() }; return }
        log(
            "BLE scan started (start ${budget.startsInWindow(now)} of 5 in the last 30 s, total ${budget.total}; " +
                (if (ext) "extended adverts, all PHYs" else "legacy adverts only") +
                (filter?.let { "; filtered to ${it.size} address(es))" } ?: ")"),
        )
    }

    private fun failed(mySession: Int, code: Int) {
        val closing: AutoCloseable?
        synchronized(lock) {
            if (mySession != session) return
            session++ // a late doStart for this session now closes its handle instead of keeping a dead scan
            closing = handle; handle = null; scanStartedNs = null
            lastFailureCode = code
            if (code == 6) holdUntilNs = time.elapsedNs() + tooFrequentHoldMs * 1_000_000L
            if (held) setStatus(SourceStatus.Error("BLE scan failed: ${BleRows.scanFailureLabel(code)} (code $code)"))
        }
        closing?.runCatching { close() }
        log("BLE scan failed: code $code ${BleRows.scanFailureLabel(code)}")
    }

    private fun logOnce(text: String) {
        if (text != lastLogged) log(text)
        lastLogged = text
    }
}
