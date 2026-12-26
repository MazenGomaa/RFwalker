package com.rfwalker.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.SessionRepository
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.app.recording.RecordingStatus
import com.rfwalker.core.survey.DemoNames
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The Survey tab: the list of recording sessions (filter, demo sessions); a session opens its own screen. */
@HiltViewModel
class SurveyViewModel @Inject constructor(
    private val repo: SessionRepository,
    registry: SourceRegistry,
    private val recording: RecordingStatus,
) : ViewModel() {
    val demoMode: StateFlow<Boolean> = registry.demoMode

    /** Rows ticked for Compare (long-press starts, Back leaves). */
    val selection = SessionSelection()
    val selected: StateFlow<Set<Long>> = selection.selected

    private val activeId: Long? get() = (recording.state.value as? RecordingState.Active)?.sessionId

    fun longPress(id: Long) = selection.longPress(id, activeId)
    /** True when selection mode used the tap. */
    fun toggleSelect(id: Long): Boolean = selection.tap(id, activeId)
    fun clearSelection() = selection.clear()
    /** True when Back left selection mode. */
    fun onBack(): Boolean = selection.onBack()

    /** Case-insensitive text matched against name and notes; blank shows everything. */
    val filter = MutableStateFlow("")

    /** True once the database has answered, so "No sessions yet." is not shown before the first load. */
    private val loaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = loaded

    private val all = MutableStateFlow<List<SessionEntity>>(emptyList())
    val totalCount: StateFlow<Int>
    val sessions: StateFlow<List<SessionEntity>>

    /** Paused ranges by session id, for the length shown in the list. */
    val paused = MutableStateFlow<Map<Long, List<LongRange>>>(emptyMap())

    init {
        viewModelScope.launch {
            repo.sessions.collect { list ->
                paused.value = repo.pausedRanges()
                all.value = list; loaded.value = true
                selection.retain(list.map { it.id }.toSet())
            }
        }
        totalCount = all.map { it.size }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
        sessions = combine(all, filter) { a, f -> matching(a, f) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    }

    /** Demo mode only: the eight demo sessions for Compare and ranking. */
    fun createDemoSessions() {
        if (!demoMode.value) return
        viewModelScope.launch { repo.createDemoSessions() }
    }

    /** Demo mode only: an empty LOG session named "Demo session N". */
    fun addDemoSession() {
        if (!demoMode.value) return
        viewModelScope.launch { repo.createEmptyForDemo(DemoNames.next(all.value.map { it.name })) }
    }

    companion object {
        fun matching(all: List<SessionEntity>, filter: String): List<SessionEntity> {
            val f = filter.trim()
            if (f.isEmpty()) return all
            return all.filter { it.name.contains(f, ignoreCase = true) || it.notes.contains(f, ignoreCase = true) }
        }
    }
}
