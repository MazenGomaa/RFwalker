package com.rfwalker.core.wifi

/**
 * Picks a palette index per SSID so that networks seen together get different colours.
 * Each SSID starts from its hash slot (so a network keeps its colour from scan to scan); when that slot is taken by
 * another SSID in the same set, it moves to the next free one. SSIDs are handled in name order, so the result does
 * not depend on scan order. With more SSIDs than colours, the palette is reused once every colour is taken.
 */
object SsidColors {
    fun assign(ssids: Collection<String>, paletteSize: Int): Map<String, Int> {
        require(paletteSize > 0) { "paletteSize must be > 0" }
        val used = BooleanArray(paletteSize)
        var free = paletteSize
        val out = LinkedHashMap<String, Int>()
        for (s in ssids.distinct().sorted()) {
            if (free == 0) { used.fill(false); free = paletteSize }
            var i = Math.floorMod(s.hashCode(), paletteSize)
            while (used[i]) i = (i + 1) % paletteSize
            used[i] = true
            free--
            out[s] = i
        }
        return out
    }
}
