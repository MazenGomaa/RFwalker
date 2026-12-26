package com.rfwalker.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurveySelectionTest {
    @Test fun longPressStartsSelection() {
        val s = SessionSelection()
        assertFalse(s.active)
        s.longPress(3, activeId = null)
        assertTrue(s.active)
        assertEquals(setOf(3L), s.selected.value)
        s.tap(4, activeId = null)
        s.tap(3, activeId = null)
        assertEquals(setOf(4L), s.selected.value)
    }

    @Test fun tapOutsideSelectionModeDoesNothing() {
        val s = SessionSelection()
        assertFalse(s.tap(3, activeId = null))
        assertTrue(s.selected.value.isEmpty())
    }

    @Test fun compareNeedsTwo() {
        val s = SessionSelection()
        s.longPress(1, null)
        assertFalse(s.canCompare)
        s.tap(2, null)
        assertTrue(s.canCompare)
    }

    @Test fun recordingSessionNotSelectable() {
        val s = SessionSelection()
        s.longPress(7, activeId = 7)
        assertFalse(s.active)
        s.longPress(1, activeId = 7)
        s.tap(7, activeId = 7)
        assertEquals(setOf(1L), s.selected.value)
    }

    @Test fun backClearsSelectionFirst() {
        val s = SessionSelection()
        assertFalse(s.onBack())
        s.longPress(1, null)
        assertTrue(s.onBack())
        assertFalse(s.active)
        assertFalse(s.onBack())
    }

    @Test fun lastUntickLeavesSelectionMode() {
        val s = SessionSelection()
        s.longPress(1, null)
        s.tap(1, null)
        assertFalse(s.active)
    }

    @Test fun deletedSessionsDropOut() {
        val s = SessionSelection()
        s.longPress(1, null); s.tap(2, null)
        s.retain(setOf(2L, 3L))
        assertEquals(setOf(2L), s.selected.value)
    }
}
