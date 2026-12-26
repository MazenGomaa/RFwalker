package com.rfwalker.app.ui

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Test

/** F24-4: a page slide cut off by a tab change is saved half-way; the tab must still open on a whole page. */
class WholePageTest {
    private val entry = TabEntry()

    @Test fun aHalfWayPageOpensWhole() {
        val pager = halfWay()
        draw { LandOnEdge(pager, "wifi") }
        assertPage(2, pager)
    }

    @Test fun aSwipeForwardOpensTheFirstPage() {
        val pager = halfWay()
        entry.request("wifi", 1)
        draw { LandOnEdge(pager, "wifi") }
        assertPage(0, pager)
    }

    @Test fun aSwipeBackOpensTheLastPage() {
        val pager = halfWay()
        entry.request("wifi", -1)
        draw { LandOnEdge(pager, "wifi") }
        assertPage(4, pager)
    }

    private fun halfWay() = PagerState(currentPage = 2, currentPageOffsetFraction = 0.4f) { 5 }

    private fun assertPage(page: Int, pager: PagerState) {
        assertEquals(page, pager.currentPage)
        assertEquals(0f, pager.currentPageOffsetFraction, 0f)
    }

    private fun draw(content: @Composable () -> Unit) {
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(NoNodes, recomposer)
        composition.setContent { CompositionLocalProvider(LocalTabEntry provides entry, content = content) }
        composition.dispose()
        recomposer.cancel()
    }

    private object NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }
}
