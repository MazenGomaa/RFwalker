package com.rfwalker.core.export

import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** CSV text rules for the export: RFC 4180 quoting, plain `.` numbers, UTF-8 BOM added by [CsvWriter.header]. */
object Csv {
    const val BOM = "﻿"
    const val EOL = "\r\n"

    /** A number already formatted by the caller (for example fixed decimals). */
    @JvmInline value class Fixed(val text: String)

    private val isoFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT)

    fun field(s: String?): String {
        if (s == null) return ""
        val needs = s.any { it == ',' || it == '"' || it == '\r' || it == '\n' } ||
            s.startsWith(' ') || s.endsWith(' ')
        return if (needs) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun num(v: Double?): String {
        if (v == null || v.isNaN() || v.isInfinite()) return ""
        return plain(v.toString())
    }

    fun num(v: Float?): String {
        if (v == null || v.isNaN() || v.isInfinite()) return ""
        return plain(v.toString())
    }

    fun fixed(v: Double?, decimals: Int): String {
        if (v == null || v.isNaN() || v.isInfinite()) return ""
        return String.format(Locale.ROOT, "%.${decimals}f", v)
    }

    fun iso(wallMs: Long, zone: ZoneId): String =
        isoFormat.format(Instant.ofEpochMilli(wallMs).atZone(zone))

    private fun plain(text: String): String {
        val s = BigDecimal(text).stripTrailingZeros()
        return if (s.signum() == 0) "0" else s.toPlainString()
    }
}

class CsvWriter(private val out: Appendable) {
    fun header(columns: List<String>) {
        out.append(Csv.BOM)
        line(columns.map { Csv.field(it) })
    }

    fun row(cells: List<Any?>) {
        line(
            cells.map { c ->
                when (c) {
                    null -> ""
                    is String -> Csv.field(c)
                    is Double -> Csv.num(c)
                    is Float -> Csv.num(c)
                    is Csv.Fixed -> c.text
                    is Boolean -> if (c) "true" else "false"
                    else -> c.toString()
                }
            },
        )
    }

    private fun line(cells: List<String>) {
        out.append(cells.joinToString(","))
        out.append(Csv.EOL)
    }
}
