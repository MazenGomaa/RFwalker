package com.rfwalker.app.ui

import com.rfwalker.core.quality.ThresholdSet
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.data.SessionDetail
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.app.recording.RecordingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Reads for the session screen (the app's [com.rfwalker.app.data.SessionDetailLoader]; a fake in JVM tests). */
interface SessionDetailSource {
    /** The session row; null once deleted. */
    fun observe(id: Long): Flow<SessionEntity?>
    /** Quality thresholds in force; a change re-loads the open session so its colours and flags follow. */
    val thresholds: Flow<ThresholdSet>
    suspend fun load(id: Long, set: ThresholdSet): SessionDetail?
    fun markers(id: Long): Flow<List<MarkerEntity>>
}

/** Edits of one session ([com.rfwalker.app.data.SessionRepository]). */
interface SessionActions {
    suspend fun rename(id: Long, name: String)
    suspend fun setNotes(id: Long, notes: String)
    suspend fun delete(id: Long)
    suspend fun setMarkerNote(sessionId: Long, number: Int, note: String?)
}

sealed interface SessionUi {
    data object Loading : SessionUi
    /** Deleted (or never existed): the screen goes back. */
    data object Gone : SessionUi
    /** The session being recorded now: no statistics until it stops. */
    data class Recording(val detail: SessionDetail) : SessionUi
    data class Ready(val detail: SessionDetail) : SessionUi
}

/** One session (route `session/{id}`). Reloads when the row changes (rename, notes) and when its recording stops. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SessionViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val source: SessionDetailSource,
    private val actions: SessionActions,
    private val recording: RecordingStatus,
) : ViewModel() {
    val id: Long = checkNotNull(saved.get<Long>("id")) { "session id missing" }

    /** Selected pager page (Summary 0, Timeline 1, SIMs 2, Markers 3). */
    val page = MutableStateFlow(0)

    /** A time the Timeline page should centre on ("Show on timeline" from Markers). */
    val focusNs = MutableStateFlow<Long?>(null)

    /** Markers by number; live while the session records. */
    val markers: StateFlow<List<MarkerEntity>> =
        source.markers(id).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val isActive: Flow<Boolean> =
        recording.state.map { (it as? RecordingState.Active)?.sessionId == id }.distinctUntilChanged()

    val ui: StateFlow<SessionUi> = combine(source.observe(id), isActive, source.thresholds) { row, active, set -> Triple(row, active, set) }
        .mapLatest { (row, active, set) ->
            if (row == null) return@mapLatest SessionUi.Gone
            val d = source.load(id, set) ?: return@mapLatest SessionUi.Gone
            if (active) SessionUi.Recording(d) else SessionUi.Ready(d)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionUi.Loading)

    private val recordingNow: Boolean get() = (recording.state.value as? RecordingState.Active)?.sessionId == id

    fun rename(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        viewModelScope.launch { actions.rename(id, n) }
    }

    fun setNotes(notes: String) { viewModelScope.launch { actions.setNotes(id, notes) } }

    /** Does nothing while this session is being recorded (stop it first). */
    fun delete() {
        if (recordingNow) return
        viewModelScope.launch { actions.delete(id) }
    }

    /** A blank note clears it. */
    fun setMarkerNote(number: Int, note: String?) {
        val n = note?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch { actions.setMarkerNote(id, number, n) }
    }

    fun showOnTimeline(elapsedNs: Long) {
        focusNs.value = elapsedNs
        page.value = TIMELINE_PAGE
    }

    companion object {
        const val TIMELINE_PAGE = 1
    }
}
