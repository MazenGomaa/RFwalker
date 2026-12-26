package com.rfwalker.core.wifi

/** What the scanner should do now. */
sealed interface ScanDecision {
    /** Call startScan(). [probe] means it is over our budget, to test whether throttling is off. */
    data class Go(val probe: Boolean) : ScanDecision
    data class Wait(val untilMs: Long) : ScanDecision
}

/**
 * Foreground startScan() budget: [limit] accepted scans per [windowMs] (Android 9+), plus detection of the
 * "Wi-Fi scan throttling" developer switch being off. Pure logic; the caller passes elapsed-realtime ms.
 *
 * Detection needs calls over the budget. They are harmless (the platform returns false and does nothing),
 * but they are the only way to learn the switch is off, so they are limited: one probe per [probeEveryMs]
 * while throttling is believed on. [offAfter] accepted probes in a row mean throttling is off; any refusal
 * puts the bucket back. Logged in docs/13-open-questions.md.
 */
class ScanBudget(
    private val limit: Int = 4,
    private val windowMs: Long = 120_000,
    private val offAfter: Int = 6,
    private val probeEveryMs: Long = 300_000,
    private val unknownBackoffMs: Long = 30_000,
) {
    private val accepted = ArrayDeque<Long>()
    private var overBudgetStreak = 0
    private var lastProbeAtMs: Long? = null
    private var blockedUntilMs = 0L

    var throttlingOff = false
        private set

    private fun prune(now: Long) {
        while (accepted.isNotEmpty() && now - accepted.first() >= windowMs) accepted.removeFirst()
    }

    private fun nextTokenAt(): Long = accepted[accepted.size - limit] + windowMs

    fun decide(now: Long): ScanDecision {
        prune(now)
        if (now < blockedUntilMs) return ScanDecision.Wait(blockedUntilMs)
        if (throttlingOff || accepted.size < limit) return ScanDecision.Go(probe = false)
        if (platformThrottle == true) return ScanDecision.Wait(nextTokenAt()) // known limit: no probing needed
        val last = lastProbeAtMs
        if (overBudgetStreak > 0 || last == null || now - last >= probeEveryMs) return ScanDecision.Go(probe = true)
        return ScanDecision.Wait(nextTokenAt())
    }

    /** Report the boolean that startScan() returned for a call made after [decide] said Go. */
    fun report(now: Long, wasAccepted: Boolean, probe: Boolean) {
        prune(now)
        if (probe) lastProbeAtMs = now
        if (wasAccepted) {
            accepted.addLast(now)
            if (probe && ++overBudgetStreak >= offAfter) { throttlingOff = true; refusalSeen = false }
        } else {
            refusedSinceStart = true
            refusalSeen = true
            overBudgetStreak = 0
            throttlingOff = false
            blockedUntilMs = if (accepted.size >= limit) nextTokenAt() else now + unknownBackoffMs
        }
    }

    /**
     * True while scans are held back and Android has actually refused a scan in this run: show the banner with a
     * countdown. A full own counter alone is not enough (S24 log 2026-11-05): with throttling off the next call is a
     * probe that Android accepts, so a banner then would claim a limit that was never seen.
     */
    fun isThrottled(now: Long): Boolean {
        prune(now)
        when (platformThrottle) {
            false -> return false
            true -> return now < blockedUntilMs || accepted.size >= limit
            null -> Unit
        }
        // While over-budget probes keep being accepted the switch is probably off: no banner during the test.
        if (throttlingOff || overBudgetStreak > 0) return false
        return now < blockedUntilMs || (refusalSeen && accepted.size >= limit)
    }

    /** Android refused a scan since throttling was last found off (or since start). */
    private var refusalSeen = false

    /** When the next scan is allowed without probing (now, if one is allowed already). */
    fun nextAllowedAtMs(now: Long): Long {
        prune(now)
        val bucket = if (!throttlingOff && accepted.size >= limit) nextTokenAt() else now
        return maxOf(bucket, blockedUntilMs, now)
    }

    /**
     * Restore a "throttling is off" finding saved by an earlier run, so the app does not need 6 probes (and show the
     * banner) after every start. Ignored once a refusal has been seen in this run. If the switch was turned back on,
     * the first refused scan clears it again through [report], exactly as a failed probe would.
     */
    fun restoreThrottlingOff() {
        if (!refusedSinceStart) throttlingOff = true
    }

    private var refusedSinceStart = false

    /** `WifiManager.isScanThrottleEnabled()` (API 30); null until read. When known it replaces the probing guess. */
    private var platformThrottle: Boolean? = null

    fun platformReports(throttleEnabled: Boolean) {
        platformThrottle = throttleEnabled
        throttlingOff = !throttleEnabled
        if (throttleEnabled) overBudgetStreak = 0
    }

    /** Callers that see a scan done by someone else (passive results) do not change the budget. */
    fun reset() {
        accepted.clear(); overBudgetStreak = 0; lastProbeAtMs = null; blockedUntilMs = 0; throttlingOff = false; refusalSeen = false
    }
}
