package com.rfwalker.core.ble

import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.ClassicDeviceReading

/** One RSSI sample for the Track graph: raw value as received and the smoothed value after it. */
data class RssiSample(val elapsedNs: Long, val rawDbm: Int, val smoothedDbm: Double)

/**
 * One device in the live list (a snapshot). [smoothedRssiDbm] is the EMA (α = 0.3) next to the raw [rawRssiDbm] of the
 * last advert that had one (null when none had: RSSI 127 = not available); it is derived, the raw value is kept. [name] is the last advertised local name seen (adverts and scan
 * responses alternate, so a later advert without the name does not erase it), else the cached name.
 */
data class BleDevice(
    val address: String,
    val kind: BleAddressKind,
    val name: String?,
    val rawRssiDbm: Int?,
    val smoothedRssiDbm: Double,
    val firstSeenNs: Long,
    val lastSeenNs: Long,
    val adverts: Long,
    val advertsPerSecond: Double,
    val companyIds: List<Int>,
    val latest: BleAdvReading?,
    val classic: ClassicDeviceReading?,
    val grey: Boolean,
) {
    val isClassic: Boolean get() = classic != null
    val isBle: Boolean get() = latest != null
}

/**
 * Per-device aggregation of BLE adverts and classic discovery results (05-bluetooth.md): first/last seen, adverts per
 * second over the last [rateWindowNs], EMA RSSI, grey after [greyNs] without an advert, dropped after [dropNs] (the
 * tracked device is never dropped). Keeps a 2-minute RSSI history for the tracked device only. Memory only; not
 * thread-safe (one owner coroutine).
 */
class BleAggregator(
    private val alpha: Double = 0.3,
    val greyNs: Long = 30_000_000_000L,
    val dropNs: Long = 120_000_000_000L,
    private val rateWindowNs: Long = 5_000_000_000L,
    private val historyNs: Long = 120_000_000_000L,
) {
    private class Entry(val address: String, val firstSeenNs: Long) {
        var lastSeenNs = firstSeenNs
        var raw: Int? = null
        var ema: Double? = null
        var count = 0L
        val recent = ArrayDeque<Long>()
        var name: String? = null
        var cachedName: String? = null
        var addressType: Int? = null
        val companies = LinkedHashSet<Int>()
        var latest: BleAdvReading? = null
        var classic: ClassicDeviceReading? = null
    }

    private val entries = LinkedHashMap<String, Entry>()
    private val history = ArrayDeque<RssiSample>()

    /** Address whose RSSI history is kept for the Track screen; changing it clears the history. */
    var tracked: String? = null
        set(value) { if (value != field) history.clear(); field = value }

    val size: Int get() = entries.size

    fun addAdverts(adverts: List<BleAdvReading>) {
        for (a in adverts.sortedBy { it.timestampNs }) {
            val e = entries.getOrPut(a.address) { Entry(a.address, a.timestampNs) }
            e.latest = a
            // A name of only spaces (some vendors send " ") is not a name; the raw advert keeps it.
            a.name?.takeIf { it.isNotBlank() }?.let { e.name = it }
            a.cachedName?.takeIf { it.isNotBlank() }?.let { e.cachedName = it }
            a.addressType?.let { e.addressType = it }
            a.manufacturerData.forEach { e.companies += it.companyId }
            sample(e, a.timestampNs, a.rssiDbm?.value)
        }
    }

    fun addClassic(c: ClassicDeviceReading) {
        val e = entries.getOrPut(c.address) { Entry(c.address, c.elapsedNs) }
        e.classic = c
        if (e.name == null) c.name?.takeIf { it.isNotBlank() }?.let { e.cachedName = it }
        c.rssiDbm?.let { sample(e, c.elapsedNs, it.value) } ?: run { e.lastSeenNs = maxOf(e.lastSeenNs, c.elapsedNs) }
    }

    /** An advert counts as seen even without an RSSI (127 = not available); only a real RSSI moves the values. */
    private fun sample(e: Entry, ns: Long, rssi: Int?) {
        e.count++
        e.lastSeenNs = maxOf(e.lastSeenNs, ns)
        e.recent.addLast(ns)
        while (e.recent.isNotEmpty() && ns - e.recent.first() > rateWindowNs) e.recent.removeFirst()
        if (rssi == null) return
        e.raw = rssi
        val ema = e.ema?.let { alpha * rssi + (1 - alpha) * it } ?: rssi.toDouble()
        e.ema = ema
        if (e.address == tracked) {
            history.addLast(RssiSample(ns, rssi, ema))
            while (history.isNotEmpty() && ns - history.first().elapsedNs > historyNs) history.removeFirst()
        }
    }

    /** Live list, strongest smoothed RSSI first; drops devices not seen for [dropNs] (except the tracked one). */
    fun devices(nowNs: Long): List<BleDevice> {
        entries.values.removeAll { it.address != tracked && nowNs - it.lastSeenNs > dropNs }
        return entries.values.map { snapshot(it, nowNs) }.sortedByDescending { it.smoothedRssiDbm }
    }

    fun device(address: String, nowNs: Long): BleDevice? = entries[address]?.let { snapshot(it, nowNs) }

    /** Tracked device's samples of the last 2 minutes before [nowNs], oldest first. */
    fun history(nowNs: Long): List<RssiSample> = history.filter { nowNs - it.elapsedNs <= historyNs }

    fun clear() { entries.clear(); history.clear() }

    private fun snapshot(e: Entry, nowNs: Long): BleDevice {
        val inWindow = e.recent.count { nowNs - it <= rateWindowNs }
        val span = (nowNs - e.firstSeenNs).coerceIn(1_000_000_000L, rateWindowNs)
        return BleDevice(
            address = e.address,
            kind = BleAddressKind.of(e.addressType, e.address),
            name = e.name ?: e.cachedName,
            rawRssiDbm = e.raw,
            smoothedRssiDbm = e.ema ?: Double.NEGATIVE_INFINITY,
            firstSeenNs = e.firstSeenNs,
            lastSeenNs = e.lastSeenNs,
            adverts = e.count,
            advertsPerSecond = inWindow * 1e9 / span,
            companyIds = e.companies.toList(),
            latest = e.latest,
            classic = e.classic,
            grey = nowNs - e.lastSeenNs > greyNs,
        )
    }
}
