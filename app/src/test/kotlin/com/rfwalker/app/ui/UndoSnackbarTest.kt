package com.rfwalker.app.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoSnackbarTest {
    @Test
    fun undoBarLeavesByItself() = runTest {
        val host = SnackbarHostState()
        val undone = async { host.showRemoved("Home") }
        runCurrent()
        val bar = host.currentSnackbarData!!
        assertEquals("Removed Home", bar.visuals.message)
        assertEquals("Undo", bar.visuals.actionLabel)
        assertEquals(SnackbarDuration.Long, bar.visuals.duration)
        bar.dismiss()
        assertFalse(undone.await())
    }

    @Test
    fun undoTapIsReported() = runTest {
        val host = SnackbarHostState()
        val undone = async { host.showRemoved("Home") }
        runCurrent()
        host.currentSnackbarData!!.performAction()
        assertTrue(undone.await())
    }
}
