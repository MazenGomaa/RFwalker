package com.rfwalker.core.wifi

/** Who made the radio behind a MAC address, from the IEEE registry. */
sealed interface MacVendor {
    data class Known(val name: String) : MacVendor
    /** Locally administered address (bit 0x02 of the first octet): randomized or virtual, no vendor. */
    data object Randomized : MacVendor
    /** Not in the bundled IEEE list. */
    data object Unknown : MacVendor
}

/**
 * IEEE MA-L vendor prefixes. Text format, one per line: 6 hex digits, a tab, the organization name
 * (built by `tools/build-oui.py` from the IEEE CSV into `app/src/main/assets/oui.txt.gzip`).
 */
class OuiTable private constructor(private val byPrefix: Map<Int, String>) {
    val size: Int get() = byPrefix.size

    /** Null when [mac] is not a MAC address. */
    fun lookup(mac: String): MacVendor? {
        val hex = mac.filter { it.isLetterOrDigit() }
        if (hex.length != 12) return null
        val first = hex.substring(0, 2).toIntOrNull(16) ?: return null
        val prefix = hex.substring(0, 6).toIntOrNull(16) ?: return null
        if (first and 0x02 != 0) return MacVendor.Randomized
        return byPrefix[prefix]?.let { MacVendor.Known(it) } ?: MacVendor.Unknown
    }

    companion object {
        val EMPTY = OuiTable(emptyMap())

        fun parse(text: String): OuiTable {
            val map = HashMap<Int, String>()
            text.lineSequence().forEach { line ->
                val tab = line.indexOf('\t')
                if (tab != 6) return@forEach
                val prefix = line.substring(0, 6).toIntOrNull(16) ?: return@forEach
                val name = line.substring(7).trim()
                if (name.isNotEmpty()) map[prefix] = name
            }
            return OuiTable(map)
        }
    }
}
