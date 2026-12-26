package com.rfwalker.core.ble

import com.rfwalker.core.format.HeldOrder

/**
 * Row order of the Devices list over time: starred first, then by signal, recomputed at most every [periodNs]. In
 * between, and for as long as the caller says `frozen` (list in use), rows keep their places: new devices go to the end,
 * gone ones drop out. The devices returned are always the ones passed in, so values stay current. Not thread-safe.
 */
class BleListOrder(private val periodNs: Long = 5_000_000_000L) {
    private var order: List<String> = emptyList()
    private var sortedNs: Long? = null

    fun apply(devices: List<BleDevice>, starred: Set<String>, nowNs: Long, frozen: Boolean): List<BleDevice> {
        val last = sortedNs
        val hold = last != null && (frozen || nowNs - last < periodNs)
        val out = HeldOrder.apply(BleOrder.starredFirst(devices, starred), order, hold) { it.address }
        order = out.map { it.address }
        if (!hold) sortedNs = nowNs
        return out
    }
}
