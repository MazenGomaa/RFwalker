package com.rfwalker.core.source

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Presents one stable [RadioSource] that delegates to [real] or [demo] depending on [demoMode].
 * When the mode changes, every current owner is released from the old implementation and
 * acquired on the new one, so screens and the recording service never notice the swap.
 *
 * The replayed reading is cleared on every switch: demo values must never linger on screen
 * as if the real radio had produced them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingSource<T : Reading>(
    override val id: SourceId,
    private val real: RadioSource<T>,
    private val demo: RadioSource<T>,
    demoMode: StateFlow<Boolean>,
    scope: CoroutineScope,
) : RadioSource<T> {
    private val lock = Any()
    private val owners = LinkedHashSet<SourceOwner>()
    private var usingDemo = demoMode.value
    private val active = MutableStateFlow(if (usingDemo) demo else real)

    private val _readings = MutableSharedFlow<ReadingBatch<T>>(
        replay = 1, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val readings: SharedFlow<ReadingBatch<T>> = _readings.asSharedFlow()

    override val status: StateFlow<SourceStatus> =
        active.flatMapLatest { it.status }.stateIn(scope, SharingStarted.Eagerly, SourceStatus.Idle)

    init {
        scope.launch { active.flatMapLatest { it.readings }.collect { _readings.emit(it) } }
        scope.launch { demoMode.collect { setDemo(it) } }
    }

    override fun start(owner: SourceOwner) = synchronized(lock) {
        if (owners.add(owner)) active.value.start(owner)
    }

    override fun stop(owner: SourceOwner) = synchronized(lock) {
        if (owners.remove(owner)) active.value.stop(owner)
    }

    private fun setDemo(wantDemo: Boolean) = synchronized(lock) {
        if (wantDemo == usingDemo) return
        val old = active.value
        val new = if (wantDemo) demo else real
        owners.forEach { old.stop(it) }
        usingDemo = wantDemo
        _readings.resetReplayCache()
        active.value = new
        owners.forEach { new.start(it) }
    }
}
