package com.rfwalker.app.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.data.CompareTable
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.TargetSummary
import com.rfwalker.core.survey.TargetKey
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Compare data ([com.rfwalker.app.data.SessionDetailLoader]; a fake in JVM tests). */
interface CompareSource {
    suspend fun compareInputs(ids: List<Long>): CompareTable
}

/** One row of the ranked list under the table. [cell] is null when the session lacks the target. */
data class RankedRow(val session: SessionEntity, val rank: Int?, val insufficient: Boolean, val cell: TargetSummary?)

/** Compare screen (route `compare/{ids}`, ids = comma list in the order chosen). */
@HiltViewModel
class CompareViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val source: CompareSource,
) : ViewModel() {
    val ids: List<Long> = parseIds(saved.get<String>("ids").orEmpty())

    private val _table = MutableStateFlow<CompareTable?>(null)
    /** Null while loading. */
    val table: StateFlow<CompareTable?> = _table

    private val _column = MutableStateFlow<TargetKey?>(null)
    val column: StateFlow<TargetKey?> = _column

    private val _ranked = MutableStateFlow<List<RankedRow>>(emptyList())
    /** Sessions of [column], best rank first, unranked last. */
    val ranked: StateFlow<List<RankedRow>> = _ranked

    init {
        viewModelScope.launch {
            val t = source.compareInputs(ids)
            _table.value = t
            if (_column.value == null) t.columns.firstOrNull()?.let(::selectColumn)
        }
    }

    fun selectColumn(key: TargetKey) {
        _column.value = key
        val t = _table.value ?: return
        val byId = t.sessions.associateBy { it.id }
        _ranked.value = t.ranks[key].orEmpty().mapNotNull { r ->
            byId[r.sessionId]?.let { RankedRow(it, r.rank, r.insufficient, t.cells[r.sessionId to key]) }
        }
    }

    companion object {
        fun parseIds(text: String): List<Long> = text.split(',').mapNotNull { it.trim().toLongOrNull() }.distinct()
    }
}
