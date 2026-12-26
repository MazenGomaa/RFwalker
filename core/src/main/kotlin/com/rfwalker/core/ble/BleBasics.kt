package com.rfwalker.core.ble

import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.units.Dbm

/** What kind of address a BLE device advertises with (Bluetooth Core spec Vol 6 Part B 1.3). */
enum class BleAddressKind(val label: String) {
    PUBLIC("public"),
    RANDOM_STATIC("random static"),
    /** Resolvable private address: changes about every 15 min; shown as "rotating". */
    RESOLVABLE("rotating"),
    NON_RESOLVABLE("non-resolvable"),
    ANONYMOUS("anonymous"),
    /** Random type, but the top two bits are the reserved pattern 10. */
    RANDOM_RESERVED("random (reserved bits)"),
    UNKNOWN("unknown type");

    /** The address changes over time (private addresses), so a star or Track on it may lose the device. */
    val rotates: Boolean get() = this == RESOLVABLE || this == NON_RESOLVABLE

    companion object {
        /**
         * From the platform's address type (API 35+) and, for random addresses, the top two bits of the most
         * significant byte: 11 static, 01 resolvable, 00 non-resolvable. Below API 35 the type is not known and the
         * bits alone cannot tell a public address from a random one, so the result is [UNKNOWN].
         */
        fun of(addressType: Int?, address: String): BleAddressKind = when (addressType) {
            BleAdvReading.ADDRESS_TYPE_PUBLIC -> PUBLIC
            BleAdvReading.ADDRESS_TYPE_ANONYMOUS -> ANONYMOUS
            BleAdvReading.ADDRESS_TYPE_RANDOM -> {
                val msb = address.take(2).toIntOrNull(16)
                when (msb?.shr(6)) {
                    3 -> RANDOM_STATIC
                    1 -> RESOLVABLE
                    0 -> NON_RESOLVABLE
                    2 -> RANDOM_RESERVED
                    else -> UNKNOWN
                }
            }
            else -> UNKNOWN
        }
    }
}

/** `ScanResult.getRssi()` as a value: 127 is the platform's "RSSI not available", never a measurement (build 20b). */
object BleRssi {
    const val UNAVAILABLE = 127

    fun of(raw: Int): Dbm? = if (raw == UNAVAILABLE) null else Dbm(raw)
}

/** BLE RSSI classes (05-bluetooth.md): ≥ −60 excellent, ≥ −75 good, ≥ −90 fair, else poor. Indicative only. */
enum class BleQuality(val label: String) {
    EXCELLENT("Excellent"), GOOD("Good"), FAIR("Fair"), POOR("Poor");

    companion object {
        /** [t] = the user's Bluetooth RSSI thresholds (defaults −60 / −75 / −90). */
        fun of(rssiDbm: Double, t: Thresholds): BleQuality = when {
            rssiDbm >= t.excellent -> EXCELLENT
            rssiDbm >= t.good -> GOOD
            rssiDbm >= t.fair -> FAIR
            else -> POOR
        }
    }
}

/**
 * When the Track screen's reading counts as live. After [TRACK_STALE_NS] without an advert the value is the last one
 * received, not a current one: the UI greys it and the beep stops (the list greys a device later, after 30 s).
 */
object BleFreshness {
    const val TRACK_STALE_NS = 5_000_000_000L

    fun isStale(nowNs: Long, lastSeenNs: Long): Boolean = nowNs - lastSeenNs > TRACK_STALE_NS
}

/** Beep interval for the Track screen: 1500 ms at −100 dBm or weaker, 100 ms at −40 dBm or stronger, linear between. */
object BeepRate {
    const val SLOWEST_MS = 1500L
    const val FASTEST_MS = 100L

    fun intervalMs(rssiDbm: Double): Long {
        val t = ((rssiDbm + 100.0) / 60.0).coerceIn(0.0, 1.0)
        return (SLOWEST_MS - t * (SLOWEST_MS - FASTEST_MS)).toLong()
    }
}

/**
 * Android allows at most [maxStarts] `startScan` calls per [windowNs] per app (05-bluetooth.md). The source asks
 * [canStart] before every start and never asks for one more. Pure bookkeeping on an injected clock.
 */
class BleStartBudget(val maxStarts: Int = 5, val windowNs: Long = 30_000_000_000L) {
    private val starts = ArrayDeque<Long>()
    var total = 0; private set

    private fun prune(nowNs: Long) { while (starts.isNotEmpty() && nowNs - starts.first() >= windowNs) starts.removeFirst() }

    fun startsInWindow(nowNs: Long): Int { prune(nowNs); return starts.size }

    fun canStart(nowNs: Long): Boolean = startsInWindow(nowNs) < maxStarts

    /** Records one start. Throws if the budget is used up: calling it then is a bug in the caller. */
    fun record(nowNs: Long) {
        check(canStart(nowNs)) { "BLE start budget exceeded" }
        starts.addLast(nowNs)
        total++
    }

    /** Elapsed ns at which the next start is allowed ([nowNs] if allowed now). */
    fun nextAllowedNs(nowNs: Long): Long { prune(nowNs); return if (starts.size < maxStarts) nowNs else starts.first() + windowNs }
}
