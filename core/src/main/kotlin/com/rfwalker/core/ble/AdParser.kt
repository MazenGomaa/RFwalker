package com.rfwalker.core.ble

import com.rfwalker.core.model.ManufacturerData
import com.rfwalker.core.model.ServiceData

/** One AD structure of an advert: the AD type byte and its data (without the length and type bytes). */
class AdStructure(val type: Int, val data: ByteArray) {
    override fun equals(other: Any?) = other is AdStructure && type == other.type && data.contentEquals(other.data)
    override fun hashCode() = type * 31 + data.contentHashCode()
    override fun toString() = "AdStructure(0x%02X, %d bytes)".format(type, data.size)
}

/** Result of splitting the raw advert bytes. [malformed] = a length ran past the end (the rest is ignored). */
data class AdParse(val structures: List<AdStructure>, val malformed: Boolean)

/**
 * Advert decoding (Bluetooth Core Supplement part A and Assigned Numbers). Everything here is derived from the raw
 * bytes / platform fields of a `BleAdvReading`; the raw values stay on the reading.
 */
object AdParser {
    private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

    /** Splits `ScanRecord.getBytes()` into AD structures. A zero length ends the data (the rest is padding). */
    fun parse(bytes: ByteArray?): AdParse {
        if (bytes == null) return AdParse(emptyList(), false)
        val out = ArrayList<AdStructure>()
        var i = 0
        while (i < bytes.size) {
            val len = bytes[i].toInt() and 0xFF
            if (len == 0) break
            if (i + 1 + len > bytes.size) return AdParse(out, true)
            val type = bytes[i + 1].toInt() and 0xFF
            out += AdStructure(type, bytes.copyOfRange(i + 2, i + 1 + len))
            i += 1 + len
        }
        return AdParse(out, false)
    }

    fun adTypeName(type: Int): String = AD_TYPES[type] ?: "AD type 0x%02X".format(type)

    private val AD_TYPES = mapOf(
        0x01 to "Flags", 0x02 to "16-bit UUIDs (incomplete)", 0x03 to "16-bit UUIDs", 0x04 to "32-bit UUIDs (incomplete)",
        0x05 to "32-bit UUIDs", 0x06 to "128-bit UUIDs (incomplete)", 0x07 to "128-bit UUIDs", 0x08 to "Short name",
        0x09 to "Name", 0x0A to "TX power", 0x0D to "Class of device", 0x0E to "Pairing hash C", 0x0F to "Pairing randomizer R",
        0x10 to "Device ID / TK", 0x11 to "Security Manager OOB flags", 0x12 to "Connection interval range",
        0x14 to "16-bit solicitation UUIDs", 0x15 to "128-bit solicitation UUIDs", 0x16 to "Service data (16-bit)",
        0x17 to "Public target address", 0x18 to "Random target address", 0x19 to "Appearance",
        0x1A to "Advertising interval", 0x1B to "LE device address", 0x1C to "LE role", 0x1D to "Pairing hash C-256",
        0x1E to "Pairing randomizer R-256", 0x1F to "32-bit solicitation UUIDs", 0x20 to "Service data (32-bit)",
        0x21 to "Service data (128-bit)", 0x22 to "LE SC confirmation", 0x23 to "LE SC random", 0x24 to "URI",
        0x25 to "Indoor positioning", 0x26 to "Transport discovery data", 0x27 to "LE supported features",
        0x28 to "Channel map update", 0x29 to "PB-ADV (mesh)", 0x2A to "Mesh message", 0x2B to "Mesh beacon",
        0x2C to "BIGInfo", 0x2D to "Broadcast code", 0x2E to "Resolvable set identifier", 0x2F to "Advertising interval (long)",
        0x30 to "Broadcast name", 0x31 to "Encrypted advertising data", 0x32 to "Periodic advertising response timing",
        0x34 to "Electronic shelf label", 0x3D to "3D information", 0xFF to "Manufacturer data",
    )

    /** Names of the set bits of the Flags AD field. */
    fun flagsLabel(flags: Int): String {
        val names = listOf(
            "LE limited discoverable", "LE general discoverable", "BR/EDR not supported",
            "LE + BR/EDR (controller)", "LE + BR/EDR (host)",
        )
        val set = names.filterIndexed { bit, _ -> flags and (1 shl bit) != 0 }
        val extra = flags and 0xE0
        return (set + if (extra != 0) listOf("reserved 0x%02X".format(extra)) else emptyList()).joinToString(", ").ifEmpty { "none" }
    }

    /** The 16-bit form of a Bluetooth base UUID ("0000180f-0000-1000-8000-00805f9b34fb" → 0x180F), else null. */
    fun short16(uuid: String): Int? {
        val u = uuid.lowercase()
        if (u.length != 36 || !u.endsWith(BASE_SUFFIX) || !u.startsWith("0000")) return null
        return u.substring(4, 8).toIntOrNull(16)
    }

    /**
     * "Battery (0x180F)", "Google Fast Pair (0xFE2C)", "Google LLC UUID (0xFEF3)" for a UUID the SIG assigned to a
     * company ([Uuid16Names]), the bare hex when unknown, or the full UUID when it is not a 16-bit base UUID.
     */
    fun uuidLabel(uuid: String): String {
        val s = short16(uuid) ?: return uuid
        val hex = "0x%04X".format(s)
        SERVICE_NAMES[s]?.let { return "$it ($hex)" }
        val e = Uuid16Names.of(s) ?: return hex
        return if (e.member) "${e.name} UUID ($hex)" else "${e.name} ($hex)"
    }

    private val SERVICE_NAMES = mapOf(
        0x1800 to "Generic Access", 0x1801 to "Generic Attribute", 0x1802 to "Immediate Alert", 0x1803 to "Link Loss",
        0x1804 to "TX Power", 0x1805 to "Current Time", 0x1809 to "Health Thermometer", 0x180A to "Device Information",
        0x180D to "Heart Rate", 0x180F to "Battery", 0x1810 to "Blood Pressure", 0x1812 to "Human Interface Device",
        0x1814 to "Running Speed and Cadence", 0x1816 to "Cycling Speed and Cadence", 0x1818 to "Cycling Power",
        0x181A to "Environmental Sensing", 0x181C to "User Data", 0x181D to "Weight Scale", 0x1826 to "Fitness Machine",
        0x1827 to "Mesh Provisioning", 0x1828 to "Mesh Proxy", 0x1844 to "Volume Control",
        0x1846 to "Coordinated Set Identification", 0x184E to "Audio Stream Control", 0x184F to "Broadcast Audio Scan",
        0x1850 to "Published Audio Capabilities", 0x1851 to "Basic Audio Announcement",
        0x1852 to "Broadcast Audio Announcement", 0x1853 to "Common Audio",
        0xFD6F to "Exposure Notification", 0xFE2C to "Google Fast Pair", 0xFEAA to "Google Eddystone",
    )

    /** Appearance value (AD type 0x19): category name from the top 10 bits, plus the raw value. */
    fun appearanceLabel(value: Int): String {
        val cat = (value shr 6) and 0x3FF
        return (APPEARANCE[cat] ?: "category $cat") + " (0x%04X)".format(value and 0xFFFF)
    }

    /** Appearance category name alone; null for "Unknown" (category 0) or a category not in the table. */
    fun appearanceCategory(value: Int): String? {
        val cat = (value shr 6) and 0x3FF
        return if (cat == 0) null else APPEARANCE[cat]
    }

    private val APPEARANCE = mapOf(
        0 to "Unknown", 1 to "Phone", 2 to "Computer", 3 to "Watch", 4 to "Clock", 5 to "Display", 6 to "Remote control",
        7 to "Eye-glasses", 8 to "Tag", 9 to "Keyring", 10 to "Media player", 11 to "Barcode scanner", 12 to "Thermometer",
        13 to "Heart rate sensor", 14 to "Blood pressure", 15 to "Human interface device", 16 to "Glucose meter",
        17 to "Running/walking sensor", 18 to "Cycling", 19 to "Control device", 20 to "Network device", 21 to "Sensor",
        22 to "Light fixture", 23 to "Fan", 24 to "HVAC", 25 to "Air conditioning", 26 to "Humidifier", 27 to "Heating",
        28 to "Access control", 29 to "Motorized device", 30 to "Power device", 31 to "Light source",
        32 to "Window covering", 33 to "Audio sink", 34 to "Audio source", 35 to "Motorized vehicle",
        36 to "Domestic appliance", 37 to "Wearable audio device", 38 to "Aircraft", 39 to "AV equipment",
        40 to "Display equipment", 41 to "Hearing aid", 42 to "Gaming", 43 to "Signage", 49 to "Pulse oximeter",
        50 to "Weight scale", 51 to "Personal mobility device", 52 to "Continuous glucose monitor", 53 to "Insulin pump",
        54 to "Medication delivery", 55 to "Spirometer", 81 to "Outdoor sports activity",
    )

    /** `BluetoothDevice.PHY_LE_*` code → name (1 1M, 2 2M, 3 Coded); 0 = unused (secondary). */
    fun phyLabel(code: Int?): String? = when (code) {
        null -> null
        0 -> "unused"
        1 -> "LE 1M"
        2 -> "LE 2M"
        3 -> "LE Coded"
        else -> "PHY $code"
    }

    fun deviceTypeLabel(code: Int?): String? = when (code) {
        null -> null
        0 -> "unknown"
        1 -> "classic"
        2 -> "LE"
        3 -> "dual (classic + LE)"
        else -> "type $code"
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    fun hexSpaced(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    internal fun u16le(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    internal fun u16be(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    internal fun u32be(b: ByteArray, i: Int): Long = (u16be(b, i).toLong() shl 16) or u16be(b, i + 2).toLong()

    internal fun uuidText(b: ByteArray, from: Int): String {
        val h = hex(b.copyOfRange(from, from + 16)).lowercase()
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }
}

/** What a known beacon or vendor format says, as label/value rows (derived; raw bytes stay on the reading). */
data class BeaconDecode(val format: String, val rows: List<Pair<String, String>>)

object BeaconDecoder {
    const val APPLE = 0x004C
    const val MICROSOFT = 0x0006

    /** Every format recognised in one advert's manufacturer and service data. */
    fun decode(manufacturer: List<ManufacturerData>, services: List<ServiceData>): List<BeaconDecode> {
        val out = ArrayList<BeaconDecode>()
        for (m in manufacturer) {
            iBeacon(m)?.let { out += it }
            altBeacon(m)?.let { out += it }
            if (m.companyId == APPLE && iBeacon(m) == null) apple(m)?.let { out += it }
            if (m.companyId == MICROSOFT) microsoft(m)?.let { out += it }
        }
        for (s in services) {
            when (AdParser.short16(s.uuid)) {
                0xFEAA -> eddystone(s.bytes)?.let { out += it }
                0xFE2C -> out += fastPair(s.bytes)
            }
        }
        return out
    }

    fun iBeacon(m: ManufacturerData): BeaconDecode? {
        val b = m.bytes
        if (m.companyId != APPLE || b.size < 23 || b[0].toInt() != 0x02 || b[1].toInt() != 0x15) return null
        return BeaconDecode(
            "iBeacon",
            listOf(
                "UUID" to AdParser.uuidText(b, 2),
                "Major" to AdParser.u16be(b, 18).toString(),
                "Minor" to AdParser.u16be(b, 20).toString(),
                "Measured power at 1 m" to "${b[22].toInt()} dBm",
            ),
        )
    }

    fun altBeacon(m: ManufacturerData): BeaconDecode? {
        val b = m.bytes
        if (b.size < 24 || (b[0].toInt() and 0xFF) != 0xBE || (b[1].toInt() and 0xFF) != 0xAC) return null
        return BeaconDecode(
            "AltBeacon",
            listOf(
                "Beacon ID" to AdParser.hex(b.copyOfRange(2, 22)),
                "Reference RSSI at 1 m" to "${b[22].toInt()} dBm",
                "Manufacturer reserved" to "0x%02X".format(b[23].toInt() and 0xFF),
            ),
        )
    }

    /**
     * Apple Continuity messages: a sequence of (type, length, data). Type names come from public research on the
     * protocol (Apple does not publish them), so they are labels only.
     */
    fun apple(m: ManufacturerData): BeaconDecode? {
        val b = m.bytes
        val rows = ArrayList<Pair<String, String>>()
        var i = 0
        while (i + 1 < b.size) {
            val type = b[i].toInt() and 0xFF
            val len = b[i + 1].toInt() and 0xFF
            if (i + 2 + len > b.size) { rows += "Rest" to AdParser.hex(b.copyOfRange(i, b.size)); break }
            rows += (APPLE_TYPES[type] ?: "Type 0x%02X".format(type)) to
                "0x%02X, %d bytes".format(type, len) + if (len > 0) ": " + AdParser.hex(b.copyOfRange(i + 2, i + 2 + len)) else ""
            i += 2 + len
        }
        return if (rows.isEmpty()) null else BeaconDecode("Apple Continuity", rows)
    }

    /** Name of an Apple Continuity message type (public research, labels only); null when unknown. */
    fun appleTypeName(type: Int): String? = APPLE_TYPES[type]

    private val APPLE_TYPES = mapOf(
        0x03 to "AirPrint", 0x05 to "AirDrop", 0x06 to "HomeKit", 0x07 to "Proximity pairing (AirPods etc.)",
        0x08 to "Hey Siri", 0x09 to "AirPlay target", 0x0A to "AirPlay source", 0x0B to "Magic Switch",
        0x0C to "Handoff", 0x0D to "Tethering target", 0x0E to "Tethering source", 0x0F to "Nearby action",
        0x10 to "Nearby info", 0x12 to "Find My", 0x16 to "Nearby action (2)",
    )

    /** Microsoft beacon: first byte is the scenario (1 Connected Devices Platform, 3 Swift Pair). */
    fun microsoft(m: ManufacturerData): BeaconDecode? {
        if (m.bytes.isEmpty()) return null
        val scenario = m.bytes[0].toInt() and 0xFF
        val label = when (scenario) {
            0x01 -> "Connected Devices Platform (Windows)"
            0x03 -> "Swift Pair"
            else -> "scenario 0x%02X".format(scenario)
        }
        return BeaconDecode("Microsoft beacon", listOf("Scenario" to label, "Data" to AdParser.hex(m.bytes)))
    }

    /** Google Fast Pair (service 0xFE2C): 3 bytes = model ID while discoverable; longer = account data (not pairing). */
    fun fastPair(b: ByteArray): BeaconDecode =
        if (b.size == 3) BeaconDecode("Google Fast Pair", listOf("State" to "discoverable", "Model ID" to "0x" + AdParser.hex(b)))
        else BeaconDecode("Google Fast Pair", listOf("State" to "not discoverable (account data)", "Data" to AdParser.hex(b)))

    /** Eddystone (service 0xFEAA): UID, URL, TLM, EID frames. */
    fun eddystone(b: ByteArray): BeaconDecode? {
        if (b.isEmpty()) return null
        return when (b[0].toInt() and 0xFF) {
            0x00 -> if (b.size < 18) null else BeaconDecode(
                "Eddystone-UID",
                listOf(
                    "TX power at 0 m" to "${b[1].toInt()} dBm",
                    "Namespace" to AdParser.hex(b.copyOfRange(2, 12)),
                    "Instance" to AdParser.hex(b.copyOfRange(12, 18)),
                ),
            )
            0x10 -> if (b.size < 3) null else BeaconDecode(
                "Eddystone-URL",
                listOf("TX power at 0 m" to "${b[1].toInt()} dBm", "URL" to eddystoneUrl(b)),
            )
            0x20 -> if (b.size < 14 || b[1].toInt() != 0) null else {
                val mv = AdParser.u16be(b, 2)
                val tempRaw = AdParser.u16be(b, 4)
                val temp = if (tempRaw == 0x8000) "—" else "%.2f °C".format(java.util.Locale.ROOT, tempRaw.toShort() / 256.0)
                BeaconDecode(
                    "Eddystone-TLM",
                    listOf(
                        "Battery" to if (mv == 0) "—" else "$mv mV",
                        "Temperature" to temp,
                        "Adverts since power-on" to AdParser.u32be(b, 6).toString(),
                        "Time since power-on" to "%.1f s".format(java.util.Locale.ROOT, AdParser.u32be(b, 10) / 10.0),
                    ),
                )
            }
            0x30 -> if (b.size < 10) null else BeaconDecode(
                "Eddystone-EID",
                listOf("TX power at 0 m" to "${b[1].toInt()} dBm", "Ephemeral ID" to AdParser.hex(b.copyOfRange(2, 10))),
            )
            else -> BeaconDecode("Eddystone", listOf("Frame type" to "0x%02X".format(b[0].toInt() and 0xFF)))
        }
    }

    private val URL_SCHEMES = listOf("http://www.", "https://www.", "http://", "https://")
    private val URL_CODES = listOf(
        ".com/", ".org/", ".edu/", ".net/", ".info/", ".biz/", ".gov/", ".com", ".org", ".edu", ".net", ".info", ".biz", ".gov",
    )

    private fun eddystoneUrl(b: ByteArray): String {
        val sb = StringBuilder(URL_SCHEMES.getOrNull(b[2].toInt() and 0xFF) ?: "?")
        for (i in 3 until b.size) {
            val c = b[i].toInt() and 0xFF
            if (c < URL_CODES.size) sb.append(URL_CODES[c]) else if (c in 0x21..0x7E) sb.append(c.toChar()) else sb.append("\\x%02X".format(c))
        }
        return sb.toString()
    }
}
