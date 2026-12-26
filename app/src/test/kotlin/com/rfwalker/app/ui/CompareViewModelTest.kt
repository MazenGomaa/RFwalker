package com.rfwalker.app.ui

import androidx.lifecycle.SavedStateHandle
import com.rfwalker.app.data.CompareTable
import com.rfwalker.app.data.MetricStatEntity
import com.rfwalker.app.data.SessionEntity
import com.rfwalker.app.data.TargetSummary
import com.rfwalker.core.survey.RatTier
import com.rfwalker.core.survey.TargetKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CompareViewModelTest {
    private fun session(id: Long) = SessionEntity(
        id = id, name = "S$id", notes = "", kind = "TIMED", startWallMs = id, startElapsedNs = 0, endWallMs = 1,
        endElapsedNs = 1, plannedLengthS = 30, lowPower = false, enabledSources = "", deviceModel = "", androidVersion = "",
        sim1Operator = null, sim2Operator = null, settingsSnapshotJson = "{}",
    )

    private fun stat(sid: Long, key: String, metric: String, median: Double, n: Int = 10) = MetricStatEntity(
        sessionId = sid, targetKey = key, metric = metric, unit = "dBm", n = n, median = median, mean = median,
        min = median, max = median, p10 = median - 3, p90 = median + 3, stdev = 1.0, extraJson = null,
    )

    private fun target(sid: Long, key: TargetKey, median: Double, tier: RatTier? = RatTier.NR_LTE, n: Int = 10) =
        TargetSummary(key, stat(sid, key.text, if (key is TargetKey.CellSim) "LTE.RSRP" else "WIFI.RSSI", median, n), null, emptyList(), null, null, tier)

    private val sim1 = TargetKey.CellSim(1)
    private val sim2 = TargetKey.CellSim(2)
    private val wifi = TargetKey.WifiConnected

    private val targets = mapOf(
        1L to listOf(target(1, sim1, -95.0), target(1, wifi, -60.0)),
        2L to listOf(target(2, sim1, -85.0), target(2, sim2, -90.0)),
        3L to listOf(target(3, sim1, -70.0, n = 2)),
    )

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    @Test fun columnsUnionOfTargets() {
        val t = CompareTable.of(listOf(session(1), session(2), session(3)), targets)
        assertEquals(listOf(sim1, sim2, wifi), t.columns)
        assertNull(t.cells[1L to sim2])
        assertEquals(-60.0, t.cells.getValue(1L to wifi).primary!!.median!!, 1e-9)
    }

    @Test fun ranksPerColumnFromRanking() {
        val t = CompareTable.of(listOf(session(1), session(2), session(3)), targets)
        assertEquals(mapOf(2L to 1, 1L to 2, 3L to null), t.ranks.getValue(sim1).associate { it.sessionId to it.rank })
        assertEquals(mapOf(2L to 1, 1L to null, 3L to null), t.ranks.getValue(sim2).associate { it.sessionId to it.rank })
    }

    @Test fun viewModelLoadsIdsInOrderAndRanksAColumn() {
        var asked: List<Long>? = null
        val source = object : CompareSource {
            override suspend fun compareInputs(ids: List<Long>): CompareTable {
                asked = ids
                return CompareTable.of(ids.map(::session), targets)
            }
        }
        val vm = CompareViewModel(SavedStateHandle(mapOf("ids" to "3,1,2")), source)
        assertEquals(listOf(3L, 1L, 2L), asked)
        assertEquals(listOf(3L, 1L, 2L), vm.table.value!!.sessions.map { it.id })
        vm.selectColumn(sim1)
        assertEquals(listOf(2L, 1L, 3L), vm.ranked.value.map { it.session.id })
        assertEquals(listOf(1, 2, null), vm.ranked.value.map { it.rank })
    }

    @Test fun badIdsAreIgnored() {
        var asked: List<Long>? = null
        val source = object : CompareSource {
            override suspend fun compareInputs(ids: List<Long>): CompareTable { asked = ids; return CompareTable.of(emptyList(), emptyMap()) }
        }
        CompareViewModel(SavedStateHandle(mapOf("ids" to "4,x,,4,5")), source)
        assertEquals(listOf(4L, 5L), asked)
    }
}
