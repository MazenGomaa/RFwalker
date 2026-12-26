package com.rfwalker.core.ble

/**
 * Bluetooth SIG 16-bit UUIDs (Assigned Numbers): the SIG service list and the UUIDs assigned to member companies,
 * bundled as `bt_uuid16.txt` in `:core` resources (built by `tools/build-uuid-names.py`). Loaded once on first use.
 */
object Uuid16Names {
    /** [member] = a UUID the SIG assigned to a company (the name is the company), else a SIG-defined service. */
    data class Entry(val name: String, val member: Boolean)

    private val table: Map<Int, Entry> by lazy { load() }

    val count: Int get() = table.size

    fun of(uuid16: Int): Entry? = table[uuid16]

    internal fun parse(lines: Sequence<String>): Map<Int, Entry> {
        val out = HashMap<Int, Entry>(1024)
        for (line in lines) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split('\t', limit = 3)
            if (parts.size != 3) continue
            val id = parts[0].toIntOrNull(16) ?: continue
            val name = parts[2].trim().ifEmpty { continue }
            out[id] = Entry(name, member = parts[1] == "M")
        }
        return out
    }

    private fun load(): Map<Int, Entry> {
        val stream = Uuid16Names::class.java.getResourceAsStream("/bt_uuid16.txt") ?: return emptyMap()
        return stream.bufferedReader(Charsets.UTF_8).useLines { parse(it) }
    }
}
