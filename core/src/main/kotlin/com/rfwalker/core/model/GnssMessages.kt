package com.rfwalker.core.model

import com.rfwalker.core.source.Reading

/**
 * One NMEA sentence as the chip sent it (`OnNmeaMessageListener`). [fixTimestampMs] is the listener's timestamp
 * (time of the fix the sentence belongs to, UTC ms). [text] is unchanged; it may carry the position (GGA, RMC, GLL,
 * GNS), so dumps mask it (`Nmea.maskPosition`).
 */
data class NmeaSentence(val elapsedNs: Long, val wallMs: Long, val fixTimestampMs: Long, val text: String) : Reading

/**
 * One `GnssNavigationMessage`: raw type/status codes and the data bytes as given. Not a data class: [data] is an
 * array, and equality is never needed.
 */
class NavMessageReading(
    val elapsedNs: Long,
    val wallMs: Long,
    val type: Int,
    val svid: Int,
    val messageId: Int,
    val submessageId: Int,
    val status: Int,
    val data: ByteArray,
) : Reading
