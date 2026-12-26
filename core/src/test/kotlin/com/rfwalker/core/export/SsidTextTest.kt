package com.rfwalker.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SsidTextTest {
    @Test fun nulBytesAreEscaped() {
        assertEquals("""\x00\x00""", SsidText.escaped("\u0000\u0000"))
        assertEquals("0000", SsidText.hex("\u0000\u0000"))
    }

    @Test fun normalNamesUnchanged() {
        assertEquals("Café 5G", SsidText.escaped("Café 5G"))
        assertEquals("436166C3A9203547", SsidText.hex("Café 5G"))
    }

    @Test fun newlineAndDelEscaped() {
        assertEquals("""a\x0A\x7F""", SsidText.escaped("a\n\u007F"))
    }

    @Test fun literalBackslashDiffersInHex() {
        assertEquals(SsidText.escaped("\u0000"), SsidText.escaped("""\x00"""))
        assertNotEquals(SsidText.hex("\u0000"), SsidText.hex("""\x00"""))
    }

    @Test fun nullStaysNullEmptyStaysEmpty() {
        assertNull(SsidText.escaped(null))
        assertNull(SsidText.hex(null))
        assertEquals("", SsidText.escaped(""))
        assertEquals("", SsidText.hex(""))
    }
}
