package com.rfwalker.app.ui

import com.rfwalker.core.quality.ThresholdSet
import androidx.lifecycle.SavedStateHandle
import com.rfwalker.app.data.MarkerEntity
import com.rfwalker.app.data.SessionCounts
import com.rfwalker.app.data.SessionDetail
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.recording.RecorderLive
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.app.recording.RecordingStatus
import com.rfwalker.core.survey.SessionKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModelTest {
    private val id = 5L
    private val session = SessionEntity(
        id = id, name = "Kitchen", notes = "", kind = SessionKind.TIMED.name, startWallMs = 0, startElapsedNs = 0,
        endWallMs = 30_000, endElapsedNs = 30_000_000_000, plannedLengthS = 30, lowPower = false, enabledSources = "",
        deviceModel = "", androidVersion = "", sim1Operator = null, sim2Operator = null, settingsSnapshotJson = "{}",
    )

    private fun detail(s: SessionEntity) = SessionDetail(
        s, emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(), null, emptyMap(),
        SessionCounts(0, 0, 0, 0, 0, 0, 0),
    )

    private class FakeSource(initial: SessionEntity?) : SessionDetailSource {
        val row = MutableStateFlow(initial)
        override fun observe(id: Long): Flow<SessionEntity?> = row
        override fun markers(id: Long): Flow<List<MarkerEntity>> = flowOf(emptyList())
        override val thresholds = MutableStateFlow(ThresholdSet.DEFAULTS)
        override suspend fun load(id: Long, set: ThresholdSet): SessionDetail? = row.value?.let {
            SessionDetail(it, emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(), null, emptyMap(),
                SessionCounts(0, 0, 0, 0, 0, 0, 0))
        }
    }

    private class FakeActions : SessionActions {
        val deleted = mutableListOf<Long>()
        val renamed = mutableListOf<Pair<Long, String>>()
        override suspend fun rename(id: Long, name: String) { renamed += id to name }
        override suspend fun setNotes(id: Long, notes: String) = Unit
        override suspend fun delete(id: Long) { deleted += id }
        override suspend fun setMarkerNote(sessionId: Long, number: Int, note: String?) = Unit
    }

    private class FakeRecording(s: RecordingState) : RecordingStatus {
        override val state = MutableStateFlow(s)
    }

    private fun active(sessionId: Long) = RecordingState.Active(
        sessionId = sessionId, kind = SessionKind.LOG, name = "x", lowPower = false, startWallMs = 0, lengthS = null,
        remainingS = null, paused = false, markers = emptyList(), live = RecorderLive(), sources = emptySet(),
    )

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    private fun vm(src: SessionDetailSource, rec: RecordingStatus = FakeRecording(RecordingState.Idle), actions: SessionActions = FakeActions()) =
        SessionViewModel(SavedStateHandle(mapOf("id" to id)), src, actions, rec)

    @Test fun readyAfterLoad() {
        val v = vm(FakeSource(session))
        assertEquals(SessionUi.Ready(detail(session)), v.ui.value)
    }

    @Test fun goneWhenDeleted() {
        val src = FakeSource(session)
        val v = vm(src)
        src.row.value = null
        assertEquals(SessionUi.Gone, v.ui.value)
    }

    @Test fun goneWhenMissing() {
        assertEquals(SessionUi.Gone, vm(FakeSource(null)).ui.value)
    }

    @Test fun recordingStateForActiveSession() {
        val rec = FakeRecording(active(id))
        val v = vm(FakeSource(session), rec)
        assertTrue(v.ui.value is SessionUi.Recording)
        rec.state.value = RecordingState.Idle
        assertTrue(v.ui.value is SessionUi.Ready)
    }

    @Test fun otherActiveSessionIsReady() {
        assertTrue(vm(FakeSource(session), FakeRecording(active(id + 1))).ui.value is SessionUi.Ready)
    }

    @Test fun deleteDisabledWhileRecording() {
        val actions = FakeActions()
        val rec = FakeRecording(active(id))
        val v = vm(FakeSource(session), rec, actions)
        v.delete()
        assertTrue(actions.deleted.isEmpty())
        rec.state.value = RecordingState.Idle
        v.delete()
        assertEquals(listOf(id), actions.deleted)
    }

    @Test fun renameReloads() {
        val src = FakeSource(session)
        val actions = FakeActions()
        val v = vm(src, actions = actions)
        v.rename("Hall")
        assertEquals(listOf(id to "Hall"), actions.renamed)
        src.row.value = session.copy(name = "Hall")
        assertEquals("Hall", (v.ui.value as SessionUi.Ready).detail.session.name)
    }
}
