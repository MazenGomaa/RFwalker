package com.rfwalker.core.source

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * One radio. Reference counted: it runs while at least one owner holds it. Sources never write to
 * the database; the Recorder (survey) subscribes and persists.
 */
interface RadioSource<T : Reading> {
    val id: SourceId
    val status: StateFlow<SourceStatus>
    val readings: SharedFlow<ReadingBatch<T>>
    fun start(owner: SourceOwner)
    fun stop(owner: SourceOwner)
}
