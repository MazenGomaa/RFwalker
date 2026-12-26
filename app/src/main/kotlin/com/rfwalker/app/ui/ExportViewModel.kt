package com.rfwalker.app.ui

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.data.ExportDao
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.SessionRepository
import com.rfwalker.app.export.ExportFiles
import com.rfwalker.app.export.RoomPageSource
import com.rfwalker.app.radio.wifi.OuiRepository
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.app.recording.RecordingStatus
import com.rfwalker.core.export.ExportNames
import com.rfwalker.core.export.ExportOptions
import com.rfwalker.core.export.ExportProgress
import com.rfwalker.core.export.ZipExporter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Export screen shows about the selection; shared by every state. */
data class ExportInfo(
    val sessions: List<SessionEntity>,
    /** Paused ranges by session id. */
    val paused: Map<Long, List<LongRange>>,
    val droppedRecording: Boolean,
    val totalRows: Long,
    val hasPositions: Boolean,
)

sealed interface ExportUiState {
    data object Loading : ExportUiState
    /** No exportable session left (all deleted, or only the one being recorded). */
    data class Empty(val droppedRecording: Boolean) : ExportUiState
    data class Ready(val info: ExportInfo) : ExportUiState
    data class Building(val info: ExportInfo, val progress: ExportProgress?) : ExportUiState
    data class Built(
        val info: ExportInfo,
        val file: File,
        val sizeBytes: Long,
        val tookMs: Long,
        val positions: Boolean,
        val message: String? = null,
    ) : ExportUiState
    data class Failed(val info: ExportInfo, val message: String) : ExportUiState
}

/** Export screen (route `export/{ids}`): builds one ZIP into `cacheDir/exports/`, then Share or Save to… use it. */
@HiltViewModel
class ExportViewModel @Inject constructor(
    saved: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val dao: ExportDao,
    private val recording: RecordingStatus,
    private val oui: OuiRepository,
    private val repo: SessionRepository,
) : ViewModel() {
    enum class Action { SHARE, SAVE }

    private val requested: List<Long> = CompareViewModel.parseIds(saved.get<String>("ids").orEmpty())
    private val files = ExportFiles(File(context.cacheDir, "exports"))

    private val _state = MutableStateFlow<ExportUiState>(ExportUiState.Loading)
    val state: StateFlow<ExportUiState> = _state

    private val _includePositions = MutableStateFlow(false)
    val includePositions: StateFlow<Boolean> = _includePositions

    private val _pending = Channel<Pair<Action, File>>(Channel.BUFFERED)
    /** One-shot: the screen opens the share sheet or the Save to… picker. */
    val pending: Flow<Pair<Action, File>> = _pending.receiveAsFlow()

    private var job: Job? = null
    private var info: ExportInfo? = null

    init {
        viewModelScope.launch { load() }
    }

    /** Re-reads the selection: drops the session being recorded and ids deleted since. */
    private suspend fun load(): ExportInfo? {
        val active = (recording.state.value as? RecordingState.Active)?.sessionId
        val found = dao.sessions(requested)
        val byId = found.associateBy { it.id }
        val dropped = active != null && active in requested
        val keep = requested.filter { it != active }.mapNotNull { byId[it] }
        if (keep.isEmpty()) {
            info = null
            _state.value = ExportUiState.Empty(dropped)
            return null
        }
        val ids = keep.map { it.id }
        val total = dao.countReading(ids) + dao.countCellSample(ids) + 2 * dao.countCellSnapshot(ids) +
            dao.countWifiAp(ids) + dao.countBleSeen(ids) + dao.countGnssSat(ids) + dao.countEvent(ids)
        val i = ExportInfo(keep, repo.pausedRanges(), dropped, total, dao.countGnssFix(ids) > 0)
        info = i
        if (_state.value !is ExportUiState.Built && _state.value !is ExportUiState.Building) _state.value = ExportUiState.Ready(i)
        return i
    }

    fun setIncludePositions(on: Boolean) {
        if (_includePositions.value == on) return
        _includePositions.value = on
        val s = _state.value
        if (s is ExportUiState.Built || s is ExportUiState.Failed) info?.let { _state.value = ExportUiState.Ready(it) }
    }

    fun build(then: Action) {
        val s = _state.value
        // The job is active before the state turns Building (load() runs first), so a fast double tap starts only one build.
        if (s is ExportUiState.Building || job?.isActive == true) return
        if (s is ExportUiState.Built && s.positions == _includePositions.value && s.file.exists()) {
            _pending.trySend(then to s.file)
            return
        }
        job = viewModelScope.launch {
            val i = load() ?: return@launch
            val positions = _includePositions.value && i.hasPositions
            _state.value = ExportUiState.Building(i, null)
            val started = SystemClock.elapsedRealtime()
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            var part: File? = null
            var committed: File? = null
            try {
                committed = withContext(Dispatchers.IO) {
                    files.clear()
                    val source = RoomPageSource(dao, i.sessions.map { it.id })
                    val p = files.partFile(ExportNames.baseName(source.sessions(), now, zone)).also { part = it }
                    val options = ExportOptions(positions, appVersion(), now, zone, oui.table.value)
                    p.outputStream().buffered(256 * 1024).use { out ->
                        ZipExporter(source).write(out, options) { prog ->
                            _state.value = ExportUiState.Building(i, prog)
                        }
                    }
                    files.commit(p)
                }
                val f = committed!!
                _state.value = ExportUiState.Built(i, f, f.length(), SystemClock.elapsedRealtime() - started, positions)
                _pending.trySend(then to f)
            } catch (e: CancellationException) {
                _state.value = ExportUiState.Ready(i)
                throw e
            } catch (e: Exception) {
                _state.value = ExportUiState.Failed(i, "Export failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                if (committed == null) part?.let { files.discard(it) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    /** Copies the built ZIP to the document the user picked. A failure leaves the built file and shows a line. */
    fun saveTo(uri: Uri) {
        val s = _state.value as? ExportUiState.Built ?: return
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri) ?: error("cannot open the chosen file")
                    out.use { o -> s.file.inputStream().use { it.copyTo(o, 256 * 1024) } }
                }.fold({ "Saved." }, { "Save failed: ${it.message ?: it.javaClass.simpleName}" })
            }
            val now = _state.value
            if (now is ExportUiState.Built && now.file == s.file) _state.value = now.copy(message = msg)
        }
    }

    private fun appVersion(): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

    override fun onCleared() {
        job?.cancel()
    }
}
