package com.rfwalker.core.export

import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class CsvTest {
    private val oldLocale = Locale.getDefault()

    @After fun restore() = Locale.setDefault(oldLocale)

    @Test fun fieldQuotesOnlyWhenNeeded() {
        assertEquals("abc", Csv.field("abc"))
        assertEquals("\"a,b\"", Csv.field("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", Csv.field("say \"hi\""))
        assertEquals("\"a\nb\"", Csv.field("a\nb"))
        assertEquals("\"a\rb\"", Csv.field("a\rb"))
        assertEquals("\" \"", Csv.field(" "))
        assertEquals("\" x\"", Csv.field(" x"))
        assertEquals("", Csv.field(null))
    }

    @Test fun unicodeKeptAsIs() {
        assertEquals("مقهى", Csv.field("مقهى"))
        assertEquals("Café ·  µ 📶", Csv.field("Café ·  µ 📶"))
    }

    @Test fun numbersPlainRootLocale() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("-97.5", Csv.num(-97.5))
        assertEquals("0.0000001", Csv.num(1.0E-7))
        assertEquals("1000000000000", Csv.num(1.0E12))
        assertEquals("0", Csv.num(-0.0))
        assertEquals("3", Csv.num(3.0))
        assertEquals("", Csv.num(Double.NaN))
        assertEquals("", Csv.num(null as Double?))
        assertEquals("12.25", Csv.num(12.25f))
    }

    @Test fun fixedDecimals() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("12.346", Csv.fixed(12.3456, 3))
        assertEquals("0.000", Csv.fixed(0.0, 3))
        assertEquals("", Csv.fixed(null, 3))
    }

    @Test fun isoWithOffset() {
        assertEquals(
            "2025-11-24T18:00:00.123+02:00",
            Csv.iso(1_764_000_000_123L, ZoneId.of("Africa/Cairo")),
        )
    }

    @Test fun writerHeaderHasBomAndCrlf() {
        val sb = StringBuilder()
        val w = CsvWriter(sb)
        w.header(listOf("a", "b"))
        w.row(listOf(1, null))
        w.row(listOf("x,y", true))
        assertEquals("﻿a,b\r\n1,\r\n\"x,y\",true\r\n", sb.toString())
    }

    @Test fun writerFormatsNumbersAndFixed() {
        val sb = StringBuilder()
        CsvWriter(sb).row(listOf(2.50, 7L, Csv.Fixed("1.500"), 1.5f))
        assertEquals("2.5,7,1.500,1.5\r\n", sb.toString())
    }
}
