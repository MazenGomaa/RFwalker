package com.rfwalker.app.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Survey list selection for Compare: a long-press starts it, taps toggle rows, Back leaves it, and the session being
 * recorded can never be selected. Unticking the last row leaves selection mode.
 */
class SessionSelection {
    private val _selected = MutableStateFlow<Set<Long>>(emptySet())
    val selected: StateFlow<Set<Long>> = _selected

    val active: Boolean get() = _selected.value.isNotEmpty()
    val canCompare: Boolean get() = _selected.value.size >= 2

    fun longPress(id: Long, activeId: Long?) {
        if (id == activeId) return
        _selected.value = _selected.value + id
    }

    /** True when the tap was used by selection mode (the row is not opened). */
    fun tap(id: Long, activeId: Long?): Boolean {
        if (!active) return false
        if (id == activeId) return true
        _selected.value = if (id in _selected.value) _selected.value - id else _selected.value + id
        return true
    }

    /** True when Back was used to leave selection mode. */
    fun onBack(): Boolean {
        if (!active) return false
        clear()
        return true
    }

    fun clear() { _selected.value = emptySet() }

    /** Drops sessions that no longer exist (deleted elsewhere). */
    fun retain(existing: Set<Long>) { _selected.value = _selected.value.intersect(existing) }
}
