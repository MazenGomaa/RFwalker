package com.rfwalker.app.debug

import android.util.Log
import com.rfwalker.app.BuildConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RfwLogTest {
    private data class Line(val priority: Int, val msg: String, val t: Throwable?)

    private val lines = mutableListOf<Line>()
    private var savedEnabled = false
    private lateinit var savedSink: (Int, String, Throwable?) -> Unit

    @Before
    fun setUp() {
        savedEnabled = RfwLog.enabled
        savedSink = RfwLog.sink
        RfwLog.sink = { p, m, t -> lines += Line(p, m, t) }
    }

    @After
    fun tearDown() {
        RfwLog.enabled = savedEnabled
        RfwLog.sink = savedSink
    }

    @Test
    fun defaultFollowsBuildType() {
        // Every test restores `enabled`, so this is still the value the object started with.
        assertEquals(BuildConfig.DEBUG, savedEnabled)
    }

    @Test
    fun offDropsLines() {
        RfwLog.enabled = false
        RfwLog.i("a")
        RfwLog.w("b")
        RfwLog.e("c", IllegalStateException())
        assertTrue(lines.isEmpty())
    }

    @Test
    fun onWritesLines() {
        RfwLog.enabled = true
        RfwLog.i("a")
        RfwLog.w("b")
        RfwLog.e("c")
        assertEquals(listOf(Line(Log.INFO, "a", null), Line(Log.WARN, "b", null), Line(Log.ERROR, "c", null)), lines)
    }

    @Test
    fun throwablePassedThrough() {
        RfwLog.enabled = true
        val boom = RuntimeException("boom")
        RfwLog.w("w", boom)
        RfwLog.e("e", boom)
        assertSame(boom, lines[0].t)
        assertSame(boom, lines[1].t)
    }
}
