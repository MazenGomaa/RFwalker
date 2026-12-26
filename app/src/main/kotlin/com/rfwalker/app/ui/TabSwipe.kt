package com.rfwalker.app.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.rfwalker.core.format.EdgeSwipe

/** Drag past the edge that changes the tab. */
private val SWIPE_THRESHOLD = 96.dp

/** Goes to the next (+1) or previous (-1) bottom tab. Does nothing outside the tabs (Track, Timeline). */
val LocalTabSwipe: ProvidableCompositionLocal<(Int) -> Unit> = staticCompositionLocalOf { {} }

/** Tells the screen a swipe opens which end of its pager to show. A tap on a tab leaves no request. */
class TabEntry {
    private var request: Pair<String, Int>? = null

    fun request(route: String, step: Int) { request = route to step }

    /** The step that opened [route], once. */
    fun take(route: String): Int? = request?.takeIf { it.first == route }?.second?.also { request = null }

    fun clear() { request = null }
}

val LocalTabEntry: ProvidableCompositionLocal<TabEntry> = staticCompositionLocalOf { TabEntry() }

/** Feeds [swipe] with a pager's drag, as seen by nested scrolling. */
private class EdgeDrag(private val swipe: EdgeSwipe, private val onSwipe: (Int) -> Unit) : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) swipe.onPager(consumed.x, available.x)
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val step = swipe.release()
        if (step != 0) onSwipe(step)
        return Velocity.Zero
    }
}

/** For a tab's pager: a drag past its first or last page changes the tab. Consumes nothing. */
@Composable
fun Modifier.tabEdgeSwipe(): Modifier {
    val go by rememberUpdatedState(LocalTabSwipe.current)
    val thresholdPx = with(LocalDensity.current) { SWIPE_THRESHOLD.toPx() }
    val swipe = remember(thresholdPx) { EdgeSwipe(thresholdPx) }
    val drag = remember(swipe) { EdgeDrag(swipe) { go(it) } }
    return pointerInput(swipe) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            swipe.start()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) swipe.cancel()
                swipe.onFinger(event.changes.first().positionChangeIgnoreConsumed().x)
            } while (event.changes.any { it.pressed })
        }
    }.nestedScroll(drag)
}

/** For a tab without a pager (Survey): any horizontal drag past the threshold changes the tab. */
@Composable
fun Modifier.tabDragSwipe(): Modifier {
    val go by rememberUpdatedState(LocalTabSwipe.current)
    val thresholdPx = with(LocalDensity.current) { SWIPE_THRESHOLD.toPx() }
    val swipe = remember(thresholdPx) { EdgeSwipe(thresholdPx) }
    return draggable(
        rememberDraggableState { swipe.onUnused(it) }, Orientation.Horizontal,
        onDragStarted = { swipe.release() },
        onDragStopped = { swipe.release().let { if (it != 0) go(it) } },
    )
}

/**
 * Opened by a swipe: show the nearest page (first going forward, last going back) instead of the one last used.
 * Otherwise the page last used, always whole: leaving during a page slide saves the pager half-way.
 * Applied before the screen's own effects start, so the old page is never opened on the way.
 */
@Composable
fun LandOnEdge(pager: PagerState, route: String) {
    val entry = LocalTabEntry.current
    DisposableEffect(Unit) {
        val step = entry.take(route)
        pager.requestScrollToPage(if (step == null) pager.currentPage else if (step > 0) 0 else pager.pageCount - 1)
        onDispose {}
    }
}
