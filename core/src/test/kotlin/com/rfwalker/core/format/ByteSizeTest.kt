package com.rfwalker.core.format

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ByteSizeTest {
    private val old = Locale.getDefault()

    @After fun restore() = Locale.setDefault(old)

    @Test fun siUnitsOneDecimalFromKb() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("0 B", ByteSize.label(0))
        assertEquals("999 B", ByteSize.label(999))
        assertEquals("1.5 kB", ByteSize.label(1_500))
        assertEquals("41.8 MB", ByteSize.label(41_800_000))
        assertEquals("2.0 GB", ByteSize.label(2_000_000_000))
    }
}
