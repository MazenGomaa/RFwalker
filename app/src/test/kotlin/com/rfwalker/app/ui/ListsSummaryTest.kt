package com.rfwalker.app.ui

import com.rfwalker.app.ui.settings.listsSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class ListsSummaryTest {
    @Test fun noneWhenBothEmpty() = assertEquals("None", listsSummary(0, 0))
    @Test fun bothCounts() = assertEquals("2 watched · 3 starred", listsSummary(2, 3))
    @Test fun oneSideEmptyStillShown() = assertEquals("0 watched · 1 starred", listsSummary(0, 1))
}
