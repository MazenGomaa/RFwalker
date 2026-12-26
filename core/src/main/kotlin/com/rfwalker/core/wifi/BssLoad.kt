package com.rfwalker.core.wifi

/**
 * BSS Load element (IEEE 802.11 element ID 11), as the AP sent it. [utilizationRaw] is 0–255 where 255 means the
 * AP sensed the channel busy 100 % of the time; [utilizationPct] is derived from it.
 */
data class BssLoad(val stationCount: Int, val utilizationRaw: Int) {
    val utilizationPct: Int get() = pctOf(utilizationRaw)

    companion object {
        /** Raw 0–255 to percent, rounded half up. */
        fun pctOf(utilizationRaw: Int): Int = (utilizationRaw * 100 + 127) / 255
    }
}

object BssLoadParser {
    const val ELEMENT_ID = 11

    /** Parses the element body (no ID/length header). Any length other than 5 is rejected as malformed. */
    fun parse(bytes: ByteArray): BssLoad? {
        if (bytes.size != 5) return null
        val count = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
        return BssLoad(stationCount = count, utilizationRaw = bytes[2].toInt() and 0xFF)
    }
}
