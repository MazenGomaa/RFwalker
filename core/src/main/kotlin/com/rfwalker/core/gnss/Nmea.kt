package com.rfwalker.core.gnss

import com.rfwalker.core.model.NmeaSentence

enum class NmeaChecksum { OK, BAD, MISSING }

/** One parsed sentence. [talker] is "GP", "GN", … or "P" for proprietary ($P…); [fields] exclude the address. */
data class NmeaParsed(val talker: String, val type: String, val fields: List<String>, val checksum: NmeaChecksum) {
    val key: String get() = talker + type
}

/**
 * Fix state reported by the chip in NMEA (measured values, not estimates): GSA fix mode (1 = no fix, 2 = 2D, 3 = 3D)
 * and DOPs, GGA quality indicator and satellite count. Null when the chip sent no such field.
 */
data class NmeaFixInfo(
    val gsaMode: Int? = null,
    val pdop: Double? = null,
    val hdop: Double? = null,
    val vdop: Double? = null,
    val gsaElapsedNs: Long? = null,
    val ggaQuality: Int? = null,
    val ggaSatellites: Int? = null,
    val ggaElapsedNs: Long? = null,
) {
    /** "2D" / "3D" / "No fix" from GSA when it is no older than [maxAgeNs]; null otherwise. */
    fun fixTypeLabel(nowNs: Long, maxAgeNs: Long = FRESH_NS): String? {
        val at = gsaElapsedNs ?: return null
        if (nowNs - at > maxAgeNs) return null
        return Nmea.fixModeLabel(gsaMode)
    }

    companion object { const val FRESH_NS = 5_000_000_000L }
}

object Nmea {
    fun parse(text: String): NmeaParsed? {
        val line = text.trim()
        if (line.length < 6 || (line[0] != '$' && line[0] != '!')) return null
        val star = line.lastIndexOf('*')
        val body = if (star > 0) line.substring(1, star) else line.substring(1)
        val checksum = if (star < 0 || star + 3 > line.length) NmeaChecksum.MISSING else {
            val given = line.substring(star + 1, star + 3).toIntOrNull(16)
            val calc = body.fold(0) { acc, c -> acc xor c.code }
            if (given == calc) NmeaChecksum.OK else NmeaChecksum.BAD
        }
        val parts = body.split(',')
        val address = parts[0]
        if (address.isEmpty()) return null
        val (talker, type) = when {
            address.startsWith("P") -> "P" to address.substring(1)
            address.length >= 5 -> address.substring(0, 2) to address.substring(2)
            else -> address to ""
        }
        return NmeaParsed(talker, type, parts.drop(1), checksum)
    }

    fun fixModeLabel(mode: Int?): String? = when (mode) {
        null -> null
        1 -> "No fix"
        2 -> "2D"
        3 -> "3D"
        else -> "mode $mode"
    }

    fun ggaQualityLabel(q: Int?): String? = when (q) {
        null -> null
        0 -> "invalid"
        1 -> "GNSS fix"
        2 -> "differential"
        3 -> "PPS"
        4 -> "RTK fixed"
        5 -> "RTK float"
        6 -> "dead reckoning"
        7 -> "manual"
        8 -> "simulation"
        else -> "code $q"
    }

    /** Folds one sentence into [prev]: GSA updates mode and DOPs, GGA quality and satellites. */
    fun updateFix(prev: NmeaFixInfo, p: NmeaParsed, elapsedNs: Long): NmeaFixInfo {
        if (p.checksum == NmeaChecksum.BAD) return prev
        fun d(i: Int) = p.fields.getOrNull(i)?.toDoubleOrNull()
        fun n(i: Int) = p.fields.getOrNull(i)?.toIntOrNull()
        return when (p.type) {
            "GSA" -> prev.copy(gsaMode = n(1), pdop = d(14), hdop = d(15), vdop = d(16), gsaElapsedNs = elapsedNs)
            "GGA" -> prev.copy(ggaQuality = n(5), ggaSatellites = n(6), ggaElapsedNs = elapsedNs)
            else -> prev
        }
    }

    /** Field ranges (0-based, after the address) that hold latitude/longitude. */
    private val POSITION_FIELDS = mapOf("GGA" to 1..4, "RMC" to 2..5, "GLL" to 0..3, "GNS" to 1..4)

    /**
     * The sentence without its line end, latitude/longitude replaced by "hidden" (for dumps and logs); other sentences
     * unchanged. A masked sentence keeps the checksum of the original sentence.
     */
    fun maskPosition(text: String): String {
        val line = text.trim()
        val p = parse(line) ?: return line
        val range = POSITION_FIELDS[p.type] ?: return line
        val star = line.lastIndexOf('*')
        val body = if (star > 0) line.substring(0, star) else line
        val tail = if (star > 0) line.substring(star) else ""
        val parts = body.split(',').toMutableList()
        for (i in range) {
            val idx = i + 1
            if (idx < parts.size && parts[idx].isNotEmpty()) parts[idx] = "hidden"
        }
        return parts.joinToString(",") + tail
    }
}

/**
 * The last [capacity] sentences, counts per sentence key ("GNGSA", "PQGSV"…), checksum failures and the chip's fix
 * info. Memory only.
 */
class NmeaLog(private val capacity: Int = 200) {
    private val recent = ArrayDeque<NmeaSentence>()
    private val counts = LinkedHashMap<String, Long>()
    var total = 0L; private set
    var badChecksums = 0L; private set
    var fix = NmeaFixInfo(); private set

    fun add(s: NmeaSentence) {
        total++
        recent.addLast(s)
        while (recent.size > capacity) recent.removeFirst()
        val p = Nmea.parse(s.text)
        val key = p?.key ?: "(unparsed)"
        counts[key] = (counts[key] ?: 0L) + 1
        if (p != null) {
            if (p.checksum == NmeaChecksum.BAD) badChecksums++
            fix = Nmea.updateFix(fix, p, s.elapsedNs)
        }
    }

    fun recent(): List<NmeaSentence> = recent.toList()
    fun counts(): Map<String, Long> = counts.toSortedMap()

    fun clear() { recent.clear(); counts.clear(); total = 0; badChecksums = 0; fix = NmeaFixInfo() }
}
