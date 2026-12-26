package com.rfwalker.core.source

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared plumbing for real and demo sources: status/readings flows and reference counting.
 * Subclasses start their work in [onStarted] and must stop it in [onStopped].
 */
abstract class BaseRadioSource<T : Reading>(override val id: SourceId) : RadioSource<T> {
    private val _status = MutableStateFlow<SourceStatus>(SourceStatus.Idle)
    private val _readings = MutableSharedFlow<ReadingBatch<T>>(
        replay = 1, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val starter = RefCountedStarter(
        onFirstOwner = { onStarted() },
        // Nothing replays after the last owner leaves: a reading from a stopped source is stale.
        onLastOwner = { onStopped(); _status.value = SourceStatus.Idle; _readings.resetReplayCache() },
    )

    final override val status: StateFlow<SourceStatus> = _status.asStateFlow()
    final override val readings: SharedFlow<ReadingBatch<T>> = _readings.asSharedFlow()

    final override fun start(owner: SourceOwner) { starter.start(owner) }
    final override fun stop(owner: SourceOwner) { starter.stop(owner) }

    val owners: Set<SourceOwner> get() = starter.owners()

    protected fun setStatus(status: SourceStatus) { _status.value = status }
    protected fun emit(batch: ReadingBatch<T>) { _readings.tryEmit(batch) }

    protected abstract fun onStarted()
    protected abstract fun onStopped()
}
