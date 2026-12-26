package com.rfwalker.core.source

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Wraps a real source so it never starts while [allowed] says no (the capability gate cut it). [allowed] is read at
 * each start, because the first-run check can switch the gate after this wrapper is built. A refused owner sees
 * `Disabled(NOT_SUPPORTED)` until it lets go; the inner source is never touched for it.
 */
class GatedSource<T : Reading>(
    private val inner: RadioSource<T>,
    private val allowed: () -> Boolean,
    scope: CoroutineScope,
) : RadioSource<T> {
    override val id: SourceId = inner.id
    private val lock = Any()
    private val refusedOwners = LinkedHashSet<SourceOwner>()
    private val refused = MutableStateFlow(false)

    override val readings: SharedFlow<ReadingBatch<T>> = inner.readings

    override val status: StateFlow<SourceStatus> =
        combine(inner.status, refused) { s, r -> if (r) SourceStatus.Disabled(DisabledReason.NOT_SUPPORTED) else s }
            .stateIn(scope, SharingStarted.Eagerly, inner.status.value)

    override fun start(owner: SourceOwner) = synchronized(lock) {
        if (owner in refusedOwners) return
        if (allowed()) inner.start(owner) else {
            refusedOwners += owner
            refused.value = true
        }
    }

    override fun stop(owner: SourceOwner) = synchronized(lock) {
        if (refusedOwners.remove(owner)) refused.value = refusedOwners.isNotEmpty() else inner.stop(owner)
    }
}
