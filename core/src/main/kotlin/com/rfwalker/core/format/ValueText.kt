package com.rfwalker.core.format

/**
 * Layout help for label / value rows. Many values are several facts joined with " · " (registration entries, carrier
 * components). Wrapped at an arbitrary point they read badly, so a long one is shown one part per line instead.
 */
object ValueText {
    /** Up to this many characters a value stays on one line (fits about 60% of a phone-width row). */
    const val ONE_LINE_MAX_CHARS = 24

    private const val SEPARATOR = " · "

    fun stacked(value: String): String {
        if (value.length <= ONE_LINE_MAX_CHARS || SEPARATOR !in value) return value
        return value.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }
}
