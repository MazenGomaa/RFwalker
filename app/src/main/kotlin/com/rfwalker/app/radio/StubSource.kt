package com.rfwalker.app.radio

import com.rfwalker.core.source.BaseRadioSource
import com.rfwalker.core.source.Reading
import com.rfwalker.core.source.SourceId

/**
 * Placeholder for a real radio source that a later phase implements. It never emits readings and
 * stays Idle, so the UI shows "—" instead of any made-up value.
 */
class StubSource<T : Reading>(id: SourceId, val implementedInPhase: Int) : BaseRadioSource<T>(id) {
    override fun onStarted() = Unit
    override fun onStopped() = Unit
}
