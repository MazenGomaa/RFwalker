package com.rfwalker.app.ui

import com.rfwalker.app.data.SessionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class SurveyFilterTest {
    private fun s(name: String, notes: String = "") = SessionEntity(
        name = name, notes = notes, kind = "LOG", startWallMs = 0, startElapsedNs = 0, endWallMs = null,
        endElapsedNs = null, plannedLengthS = null, lowPower = false, enabledSources = "", deviceModel = "",
        androidVersion = "", sim1Operator = null, sim2Operator = null, settingsSnapshotJson = "{}",
    )

    private val all = listOf(s("Café:5G spot"), s("Kitchen", notes = "near the CAFÉ wall"), s("Office"))

    @Test fun blankShowsAll() = assertEquals(all, SurveyViewModel.matching(all, "  "))

    @Test fun caseInsensitiveOnNameAndNotes() =
        assertEquals(listOf("Café:5G spot", "Kitchen"), SurveyViewModel.matching(all, "café").map { it.name })

    @Test fun noMatchIsEmpty() = assertEquals(emptyList<SessionEntity>(), SurveyViewModel.matching(all, "garage"))
}
