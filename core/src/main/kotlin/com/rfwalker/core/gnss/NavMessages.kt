package com.rfwalker.core.gnss

import com.rfwalker.core.model.NavMessageReading

/**
 * Labels for `GnssNavigationMessage` codes (copies of the platform constants; `PlatformConstantsTest` checks them).
 */
object NavMessageLabels {
    const val TYPE_UNKNOWN = 0
    const val TYPE_GPS_L1CA = 0x0101
    const val TYPE_GPS_L2CNAV = 0x0102
    const val TYPE_GPS_L5CNAV = 0x0103
    const val TYPE_GPS_CNAV2 = 0x0104
    const val TYPE_SBS = 0x0201
    const val TYPE_GLO_L1CA = 0x0301
    const val TYPE_QZS_L1CA = 0x0401
    const val TYPE_BDS_D1 = 0x0501
    const val TYPE_BDS_D2 = 0x0502
    const val TYPE_BDS_CNAV1 = 0x0503
    const val TYPE_BDS_CNAV2 = 0x0504
    const val TYPE_GAL_I = 0x0601
    const val TYPE_GAL_F = 0x0602
    const val TYPE_IRN_L5CA = 0x0701
    const val TYPE_IRN_L5 = 0x0702
    const val TYPE_IRN_L1 = 0x0703

    const val STATUS_UNKNOWN = 0
    const val STATUS_PARITY_PASSED = 1
    const val STATUS_PARITY_REBUILT = 2

    private val TYPES = mapOf(
        TYPE_UNKNOWN to "Unknown", TYPE_GPS_L1CA to "GPS L1 C/A (LNAV)", TYPE_GPS_L2CNAV to "GPS L2 CNAV",
        TYPE_GPS_L5CNAV to "GPS L5 CNAV", TYPE_GPS_CNAV2 to "GPS CNAV-2", TYPE_SBS to "SBAS",
        TYPE_GLO_L1CA to "GLONASS L1 C/A", TYPE_QZS_L1CA to "QZSS L1 C/A", TYPE_BDS_D1 to "BeiDou D1",
        TYPE_BDS_D2 to "BeiDou D2", TYPE_BDS_CNAV1 to "BeiDou CNAV1", TYPE_BDS_CNAV2 to "BeiDou CNAV2",
        TYPE_GAL_I to "Galileo I/NAV", TYPE_GAL_F to "Galileo F/NAV", TYPE_IRN_L5CA to "NavIC L5 C/A",
        TYPE_IRN_L5 to "NavIC L5", TYPE_IRN_L1 to "NavIC L1",
    )

    fun type(code: Int): String = TYPES[code] ?: "type 0x${Integer.toHexString(code)}"

    fun status(code: Int): String = when (code) {
        STATUS_UNKNOWN -> "unknown"
        STATUS_PARITY_PASSED -> "parity passed"
        STATUS_PARITY_REBUILT -> "parity rebuilt"
        else -> "code $code"
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { String.format("%02X", it.toInt() and 0xFF) }
}

/** GPS L1 C/A subframe header, derived from the raw words (never stored). */
data class GpsLnavHeader(val preambleOk: Boolean, val subframeId: Int, val towSeconds: Int)

/**
 * Light decode of a GPS L1 C/A subframe (owner decision: subframe ID and time of week only).
 * Android packs the 10 words of 30 bits each into the low 30 bits of 4-byte big-endian words (40 bytes).
 * Word 1 (TLM) starts with the preamble 0x8B; word 2 (HOW) holds the 17-bit TOW count (× 6 s = GPS time of week at
 * the start of the next subframe) and the 3-bit subframe ID. Per IS-GPS-200 the HOW data bits are inverted when bit 30
 * of the previous word (D30*) is 1.
 */
object GpsLnav {
    fun word(data: ByteArray, i: Int): Int? {
        if (data.size < (i + 1) * 4) return null
        var w = 0
        for (b in 0 until 4) w = (w shl 8) or (data[i * 4 + b].toInt() and 0xFF)
        return w and 0x3FFFFFFF
    }

    fun header(m: NavMessageReading): GpsLnavHeader? {
        if (m.type != NavMessageLabels.TYPE_GPS_L1CA && m.type != NavMessageLabels.TYPE_QZS_L1CA) return null
        val tlm = word(m.data, 0) ?: return null
        var how = word(m.data, 1) ?: return null
        // TLM data bits 1-24 are inverted too when its own D30* (bit 30 of the word before) was 1; the preamble is
        // checked both ways.
        val preamble = (tlm ushr 22) and 0xFF
        val preambleOk = preamble == 0x8B || preamble == (0x8B xor 0xFF)
        if (tlm and 1 != 0) how = how xor (0xFFFFFF shl 6) and 0x3FFFFFFF
        val tow = (how ushr 13) and 0x1FFFF
        val subframe = (how ushr 8) and 0x7
        return GpsLnavHeader(preambleOk, subframe, tow * 6)
    }
}

/** Last [capacity] navigation messages and counts per type/status. Memory only. */
class NavMessageLog(private val capacity: Int = 200) {
    private val recent = ArrayDeque<NavMessageReading>()
    private val counts = LinkedHashMap<Int, Long>()
    var total = 0L; private set
    /** Messages whose status is not "parity passed" or "parity rebuilt". */
    var unverified = 0L; private set

    fun add(m: NavMessageReading) {
        total++
        recent.addLast(m)
        while (recent.size > capacity) recent.removeFirst()
        counts[m.type] = (counts[m.type] ?: 0L) + 1
        if (m.status != NavMessageLabels.STATUS_PARITY_PASSED && m.status != NavMessageLabels.STATUS_PARITY_REBUILT) unverified++
    }

    fun recent(): List<NavMessageReading> = recent.toList()
    fun counts(): Map<Int, Long> = counts.toSortedMap()
    fun clear() { recent.clear(); counts.clear(); total = 0; unverified = 0 }
}
