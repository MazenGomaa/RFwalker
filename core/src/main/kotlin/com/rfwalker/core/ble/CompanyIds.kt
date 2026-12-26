package com.rfwalker.core.ble

/**
 * Bluetooth SIG company identifiers (Assigned Numbers), the whole list, bundled as `bt_company_ids.txt` in `:core`
 * resources (built by `tools/build-company-ids.py`). Loaded once on first use. Unknown IDs show as hex.
 */
object CompanyIds {
    private val table: Map<Int, String> by lazy { load() }

    val count: Int get() = table.size

    fun name(id: Int): String? = table[id]

    /** "Apple, Inc. (0x004C)" or just "0x1234" when the ID is not in the list. */
    fun label(id: Int): String = name(id)?.let { "$it (${hex(id)})" } ?: hex(id)

    fun hex(id: Int): String = "0x%04X".format(id and 0xFFFF)

    internal fun parse(lines: Sequence<String>): Map<Int, String> {
        val out = HashMap<Int, String>(4096)
        for (line in lines) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val id = line.substring(0, tab).toIntOrNull(16) ?: continue
            out[id] = line.substring(tab + 1).trim()
        }
        return out
    }

    private fun load(): Map<Int, String> {
        val stream = CompanyIds::class.java.getResourceAsStream("/bt_company_ids.txt") ?: return emptyMap()
        return stream.bufferedReader(Charsets.UTF_8).useLines { parse(it) }
    }
}
