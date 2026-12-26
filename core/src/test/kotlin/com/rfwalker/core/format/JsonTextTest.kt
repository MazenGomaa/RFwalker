package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonTextTest {
    @Test fun jsonEscapes() {
        val s = JsonText.obj("a" to "x\"y\n", "b" to null, "c" to 1.5, "d" to listOf(1, true))
        assertEquals("{\"a\":\"x\\\"y\\n\",\"b\":null,\"c\":1.5,\"d\":[1,true]}", s)
    }

    @Test fun jsonNaNIsNull() {
        assertEquals("{\"a\":null,\"b\":null,\"c\":null}", JsonText.obj("a" to Double.NaN, "b" to Double.POSITIVE_INFINITY, "c" to Float.NaN))
    }

    @Test fun controlCharsBackslashAndUnicode() {
        assertEquals("{\"k\\\\\":\"\\t\\u0001Café\"}", JsonText.obj("k\\" to "\t\u0001Café"))
    }

    @Test fun nestedMapAndLong() {
        assertEquals("{\"m\":{\"x\":12345678901,\"y\":[]}}", JsonText.obj("m" to mapOf("x" to 12345678901L, "y" to emptyList<Any?>())))
    }

    @Test fun parseNumbersStringsNullNested() {
        val m = JsonText.parseObject("""{"a":-1.5,"b":12345678901,"c":"x\"y\né","d":null,"e":{"f":[1,true,false]}}""")!!
        assertEquals(-1.5, m["a"])
        assertEquals(12345678901.0, m["b"])
        assertEquals("x\"y\né", m["c"])
        assertTrue(m.containsKey("d")); assertEquals(null, m["d"])
        assertEquals(mapOf("f" to listOf(1.0, true, false)), m["e"])
    }

    @Test fun parseRoundTripsWriter() {
        val text = JsonText.obj("k\\" to "\t\u0001Café", "n" to 2, "l" to listOf("a", null))
        assertEquals(mapOf("k\\" to "\t\u0001Café", "n" to 2.0, "l" to listOf("a", null)), JsonText.parseObject(text))
    }

    @Test fun parseBadTextIsNull() {
        assertEquals(null, JsonText.parseObject("{\"a\":"))
        assertEquals(null, JsonText.parseObject("[1]"))
        assertEquals(null, JsonText.parseObject("{} x"))
        assertEquals(null, JsonText.parseObject(""))
    }
}
