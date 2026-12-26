package com.rfwalker.core.capability

import com.rfwalker.core.source.SourceId

/** The feature that decides whether a recordable source may run; null = not gated (tinySA, classic scan). */
fun sourceFeature(id: SourceId): Feature? = when (id) {
    SourceId.CELLULAR -> Feature.CELLULAR
    SourceId.WIFI -> Feature.WIFI
    SourceId.BLE -> Feature.BLE_SCAN
    SourceId.GNSS -> Feature.GNSS
    SourceId.BT_CLASSIC, SourceId.TINYSA -> null
}

/** The four recordable sources this run may start (Record screen, recording service). */
fun FeatureGate.allowedSources(): Set<SourceId> =
    listOf(SourceId.CELLULAR, SourceId.WIFI, SourceId.BLE, SourceId.GNSS)
        .filter { id -> sourceFeature(id)?.let { isOn(it) } ?: true }
        .toSet()
