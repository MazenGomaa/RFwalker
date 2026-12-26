package com.rfwalker.core.wifi

import com.rfwalker.core.model.RawIe

/** WPS attributes an AP broadcasts in its beacon (vendor element 00:50:F2 type 4). */
data class WpsInfo(
    val deviceName: String? = null,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val modelNumber: String? = null,
    val serialNumber: String? = null,
)

/**
 * Values parsed from an AP's information elements. Null = the AP did not send the element (or it was malformed),
 * which means "unknown", not "no". Everything here is derived from [RawIe] bytes, which stay stored raw.
 */
data class BeaconInfo(
    val countryCode: String? = null,
    val countryEnvironment: String? = null,
    val powerConstraintDb: Int? = null,
    /** TPC Report transmit power. Its link margin field is reserved (0) in beacons, so it is not parsed. */
    val txPowerDbm: Int? = null,
    val htStreams: Int? = null,
    val vhtStreams: Int? = null,
    val heStreams: Int? = null,
    val eht: Boolean = false,
    val fastRoaming11r: Boolean? = null,
    val neighborReport11k: Boolean? = null,
    val bssTransition11v: Boolean? = null,
    val interworking: Boolean? = null,
    val ftmResponder: Boolean? = null,
    val wps: WpsInfo? = null,
    val vendorOuis: List<String> = emptyList(),
    val mldMac: String? = null,
) {
    /** Most spatial streams any capability element advertises (receive side). */
    val spatialStreams: Int? get() = listOfNotNull(heStreams, vhtStreams, htStreams).maxOrNull()

    /** Chip maker guessed from vendor elements: a hint only, labelled so in the UI. */
    val chipVendorHint: String? get() = vendorOuis.firstNotNullOfOrNull { BeaconIes.CHIP_VENDORS[it] }
}

object BeaconIes {
    const val COUNTRY = 7
    const val POWER_CONSTRAINT = 32
    const val TPC_REPORT = 35
    const val HT_CAPABILITIES = 45
    const val MOBILITY_DOMAIN = 54
    const val RM_ENABLED_CAPABILITIES = 70
    const val EXTENDED_CAPABILITIES = 127
    const val VHT_CAPABILITIES = 191
    const val VENDOR_SPECIFIC = 221
    const val EXTENSION = 255
    const val EXT_HE_CAPABILITIES = 35
    const val EXT_MULTI_LINK = 107
    const val EXT_EHT_CAPABILITIES = 108

    /** Vendor element OUIs of common Wi-Fi chip makers. WMM (Microsoft OUI) is a standard, not a chip. */
    val CHIP_VENDORS = mapOf(
        "00:10:18" to "Broadcom", "00:03:7F" to "Qualcomm (Atheros)", "8C:FD:F0" to "Qualcomm",
        "00:0C:E7" to "MediaTek", "00:0C:43" to "MediaTek (Ralink)", "00:E0:4C" to "Realtek",
        "00:17:F2" to "Apple", "00:90:4C" to "Broadcom (Epigram)", "00:13:74" to "Atheros",
    )

    fun parse(ies: List<RawIe>): BeaconInfo {
        var info = BeaconInfo()
        val ouis = ArrayList<String>()
        for (ie in ies) {
            val b = ie.bytes
            // Every element is parsed on its own; a bad one only loses its own fields.
            runCatching {
                info = when {
                    ie.id == COUNTRY && b.size >= 3 -> info.copy(
                        countryCode = String(charArrayOf(b[0].toInt().toChar(), b[1].toInt().toChar())),
                        countryEnvironment = when (b[2].toInt().toChar()) { 'I' -> "indoor"; 'O' -> "outdoor"; ' ' -> "any"; 'X' -> "non-country"; else -> null },
                    )
                    ie.id == POWER_CONSTRAINT && b.size == 1 -> info.copy(powerConstraintDb = u(b[0]))
                    ie.id == TPC_REPORT && b.size == 2 -> info.copy(txPowerDbm = b[0].toInt())
                    ie.id == HT_CAPABILITIES && b.size >= 26 ->
                        info.copy(htStreams = (0 until 4).lastOrNull { b[3 + it].toInt() != 0 }?.plus(1))
                    ie.id == VHT_CAPABILITIES && b.size >= 12 -> info.copy(vhtStreams = streamsFromMap(u(b[4]) or (u(b[5]) shl 8)))
                    ie.id == EXTENSION && ie.idExt == EXT_HE_CAPABILITIES && b.size >= 19 ->
                        info.copy(heStreams = streamsFromMap(u(b[17]) or (u(b[18]) shl 8)))
                    ie.id == EXTENSION && ie.idExt == EXT_EHT_CAPABILITIES -> info.copy(eht = true)
                    ie.id == EXTENSION && ie.idExt == EXT_MULTI_LINK && b.size >= 9 && (u(b[0]) and 0x07) == 0 ->
                        info.copy(mldMac = (3 until 9).joinToString(":") { "%02x".format(u(b[it])) })
                    ie.id == MOBILITY_DOMAIN && b.size == 3 -> info.copy(fastRoaming11r = true)
                    ie.id == RM_ENABLED_CAPABILITIES && b.size == 5 -> info.copy(neighborReport11k = bit(b, 1))
                    ie.id == EXTENDED_CAPABILITIES -> info.copy(
                        bssTransition11v = bitOrNull(b, 19), interworking = bitOrNull(b, 31), ftmResponder = bitOrNull(b, 70),
                    )
                    ie.id == VENDOR_SPECIFIC && b.size >= 3 -> {
                        val oui = (0 until 3).joinToString(":") { "%02X".format(u(b[it])) }
                        if (oui !in ouis) ouis += oui
                        if (oui == "00:50:F2" && b.size >= 4 && u(b[3]) == 4) info.copy(wps = parseWps(b)) else info
                    }
                    else -> info
                }
            }
        }
        return info.copy(vendorOuis = ouis)
    }

    /** VHT/HE MCS map: 2 bits per stream (1..8), 3 = not supported. Highest supported stream count, or null. */
    private fun streamsFromMap(map: Int): Int? = (1..8).lastOrNull { ss -> (map shr ((ss - 1) * 2)) and 0x3 != 0x3 }

    private fun parseWps(b: ByteArray): WpsInfo {
        var w = WpsInfo()
        var i = 4
        while (i + 4 <= b.size) {
            val type = (u(b[i]) shl 8) or u(b[i + 1])
            val len = (u(b[i + 2]) shl 8) or u(b[i + 3])
            if (i + 4 + len > b.size) break // truncated attribute: stop, keep what was read
            val value = String(b, i + 4, len, Charsets.UTF_8).trimEnd('\u0000').takeIf { it.isNotBlank() }
            w = when (type) {
                0x1011 -> w.copy(deviceName = value)
                0x1021 -> w.copy(manufacturer = value)
                0x1023 -> w.copy(modelName = value)
                0x1024 -> w.copy(modelNumber = value)
                0x1042 -> w.copy(serialNumber = value)
                else -> w
            }
            i += 4 + len
        }
        return w
    }

    private fun u(b: Byte) = b.toInt() and 0xFF
    private fun bit(b: ByteArray, n: Int) = (u(b[n / 8]) shr (n % 8)) and 1 == 1
    private fun bitOrNull(b: ByteArray, n: Int): Boolean? = if (n / 8 < b.size) bit(b, n) else null
}

/**
 * Theoretical maximum PHY rate (Mbps) for a standard, width and stream count: highest MCS, shortest guard interval.
 * Derived only, never a measurement. Null when an input is unknown.
 */
object PhyRate {
    private val perStream: Map<Int, Map<Int, Double>> = mapOf(
        4 to mapOf(20 to 72.2, 40 to 150.0), // HT MCS 7, 400 ns GI
        5 to mapOf(20 to 86.7, 40 to 200.0, 80 to 433.3, 160 to 866.7), // VHT MCS 8 (20 MHz) / 9
        6 to mapOf(20 to 143.4, 40 to 286.8, 80 to 600.5, 160 to 1201.0), // HE MCS 11, 0.8 us GI
        8 to mapOf(20 to 172.1, 40 to 344.1, 80 to 720.6, 160 to 1441.2, 320 to 2882.4), // EHT (11be = 8) MCS 13
    )

    fun maxMbps(standardCode: Int, widthMhz: Int?, streams: Int?): Double? {
        if (standardCode == 1) return 54.0 // legacy a/b/g
        val rate = perStream[standardCode]?.get(widthMhz ?: return null) ?: return null
        return rate * (streams ?: return null)
    }
}
