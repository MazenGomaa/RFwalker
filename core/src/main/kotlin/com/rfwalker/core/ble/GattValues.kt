package com.rfwalker.core.ble

import java.util.Locale

/**
 * GATT characteristic helpers: SIG names, which characteristics are read at once (owner decision 2026-11-09: only
 * the usual open ones; everything else on tap), and decoded text for known values. Derived only; the bytes are kept.
 */
object GattValues {
    private const val PROP_READ = 0x02

    fun short16(uuid: String): Int? = AdParser.short16(uuid)

    /** Service → characteristics read at once. An empty set = every characteristic of that service. */
    private val AUTO_READ: Map<Int, Set<Int>> = mapOf(
        0x1800 to setOf(0x2A00, 0x2A01, 0x2A04), // Generic Access: name, appearance, preferred connection parameters
        0x180A to emptySet(), // Device Information: all
        0x180F to setOf(0x2A19), // Battery level
        0x1804 to setOf(0x2A07), // TX power level
    )

    fun autoRead(serviceUuid: String, charUuid: String, properties: Int): Boolean {
        if (properties and PROP_READ == 0) return false
        val chars = AUTO_READ[short16(serviceUuid) ?: return false] ?: return false
        return chars.isEmpty() || short16(charUuid) in chars
    }

    private val CHAR_NAMES = mapOf(
        0x2A00 to "Device Name", 0x2A01 to "Appearance", 0x2A02 to "Peripheral Privacy Flag",
        0x2A03 to "Reconnection Address", 0x2A04 to "Peripheral Preferred Connection Parameters",
        0x2A05 to "Service Changed", 0x2A07 to "Tx Power Level", 0x2A19 to "Battery Level",
        0x2A23 to "System ID", 0x2A24 to "Model Number", 0x2A25 to "Serial Number", 0x2A26 to "Firmware Revision",
        0x2A27 to "Hardware Revision", 0x2A28 to "Software Revision", 0x2A29 to "Manufacturer Name",
        0x2A2A to "IEEE 11073-20601 Regulatory Data", 0x2A37 to "Heart Rate Measurement", 0x2A38 to "Body Sensor Location",
        0x2A4A to "HID Information", 0x2A4B to "Report Map", 0x2A4D to "Report", 0x2A50 to "PnP ID",
        0x2AA6 to "Central Address Resolution", 0x2AC9 to "Resolvable Private Address Only",
        0x2B29 to "Client Supported Features", 0x2B2A to "Database Hash", 0x2B3A to "Server Supported Features",
    )

    /** "Battery Level (0x2A19)", "Battery (0x180F)", the hex for an unknown 16-bit UUID, else the full UUID. */
    fun name(uuid: String): String {
        val s = short16(uuid) ?: return uuid
        CHAR_NAMES[s]?.let { return "$it (0x%04X)".format(s) }
        return AdParser.uuidLabel(uuid)
    }

    /** Decoded text for known characteristics; other values as UTF-8 when every character is printable; else null. */
    fun decode(charUuid: String, value: ByteArray): String? {
        if (value.isEmpty()) return null
        return when (short16(charUuid)) {
            0x2A00, 0x2A24, 0x2A25, 0x2A26, 0x2A27, 0x2A28, 0x2A29 -> String(value, Charsets.UTF_8).trimEnd('\u0000')
            0x2A01 -> if (value.size >= 2) AdParser.appearanceLabel(AdParser.u16le(value, 0)) else null
            0x2A19 -> "${value[0].toInt() and 0xFF} %"
            0x2A07 -> "${value[0].toInt()} dBm"
            0x2A04 -> if (value.size >= 8) connParams(value) else null
            0x2A23 -> AdParser.hexSpaced(value)
            0x2A50 -> if (value.size >= 7) pnpId(value) else null
            else -> printable(value)
        }
    }

    private fun connParams(b: ByteArray): String {
        val min = AdParser.u16le(b, 0) * 1.25
        val max = AdParser.u16le(b, 2) * 1.25
        val latency = AdParser.u16le(b, 4)
        val timeoutMs = AdParser.u16le(b, 6) * 10
        return String.format(Locale.ROOT, "interval %.2f–%.2f ms, latency %d, timeout %d ms", min, max, latency, timeoutMs)
    }

    private fun pnpId(b: ByteArray): String {
        val source = b[0].toInt() and 0xFF
        val vendor = AdParser.u16le(b, 1)
        val vendorText = when (source) {
            1 -> CompanyIds.label(vendor)
            else -> "0x%04X".format(vendor)
        }
        val src = when (source) { 1 -> "SIG"; 2 -> "USB"; else -> "code $source" }
        // Company names go in after format(): a '%' in a name must not be read as a conversion.
        val rest = ", product 0x%04X, version 0x%04X".format(AdParser.u16le(b, 3), AdParser.u16le(b, 5))
        return "source $src, vendor $vendorText$rest"
    }

    private fun printable(b: ByteArray): String? {
        val s = String(b, Charsets.UTF_8)
        if (s.contains('�')) return null
        val t = s.trimEnd('\u0000')
        return t.takeIf { it.isNotEmpty() && it.all { c -> !c.isISOControl() } }
    }
}
