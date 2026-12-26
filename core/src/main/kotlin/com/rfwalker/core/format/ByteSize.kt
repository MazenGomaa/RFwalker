package com.rfwalker.core.format

import java.util.Locale

/** File sizes in SI units like Android's own ("41.8 MB"): bytes as a whole number, one decimal from kB up. */
object ByteSize {
    fun label(bytes: Long): String {
        if (bytes < 1000) return "$bytes B"
        val units = listOf("kB", "MB", "GB", "TB")
        var v = bytes / 1000.0
        var i = 0
        while (v >= 999.95 && i < units.lastIndex) { v /= 1000.0; i++ }
        return String.format(Locale.ROOT, "%.1f %s", v, units[i])
    }
}
