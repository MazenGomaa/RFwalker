package com.rfwalker.core.ble

import com.rfwalker.core.model.BleAdvReading

/**
 * What a nameless device's advert says about it. Derived from the advert content, never a name: the UI shows it in
 * place of "<no name>" in a different style, and [basis] says where it came from.
 */
data class BleIdentity(val label: String, val basis: String)

/**
 * Builds a [BleIdentity] from public advert content, most specific first: a known vendor format (Apple Continuity,
 * Microsoft, Google Fast Pair, iBeacon, Eddystone, AltBeacon), the Appearance field, a 16-bit service UUID (SIG
 * service or a UUID the SIG assigned to a company), the manufacturer's company ID, and for classic-only devices the
 * major device class. At most two parts are joined with " · ". Null when the advert says nothing useful.
 */
object BleIdentify {
    fun of(d: BleDevice): BleIdentity? = of(d.latest, d.companyIds, d.classic?.majorClass)

    fun of(a: BleAdvReading?, companyIds: List<Int>, classicMajorClass: Int?): BleIdentity? {
        val parts = ArrayList<String>()
        val basis = ArrayList<String>()
        var vendorNamed = false
        if (a != null) {
            format(a)?.let { (label, from, vendor) -> parts += label; basis += from; vendorNamed = vendor }
            appearance(a)?.let { (label, from) -> parts += label; basis += from }
            if (parts.isEmpty()) service(a)?.let { (label, from, vendor) -> parts += label; basis += from; vendorNamed = vendor }
        }
        if (!vendorNamed && parts.size < 2) {
            companyIds.firstOrNull()?.let { id ->
                parts += CompanyIds.name(id) ?: "company ${CompanyIds.hex(id)}"
                basis += "company ID ${CompanyIds.hex(id)}"
            }
        }
        if (parts.isEmpty()) majorClassLabel(classicMajorClass)?.let { parts += it; basis += "classic device class" }
        if (parts.isEmpty()) return null
        return BleIdentity(parts.take(2).joinToString(" · "), basis.take(2).joinToString(", "))
    }

    private data class Hint(val label: String, val basis: String, val vendor: Boolean)

    private fun format(a: BleAdvReading): Hint? {
        for (m in a.manufacturerData) {
            if (BeaconDecoder.iBeacon(m) != null) return Hint("iBeacon", "iBeacon frame", true)
            if (BeaconDecoder.altBeacon(m) != null) return Hint("AltBeacon", "AltBeacon frame", false)
            if (m.companyId == BeaconDecoder.APPLE && m.bytes.isNotEmpty()) {
                val type = m.bytes[0].toInt() and 0xFF
                val name = BeaconDecoder.appleTypeName(type)
                return Hint(if (name != null) "Apple · $name" else "Apple device", "Apple Continuity type 0x%02X".format(type), true)
            }
            if (m.companyId == BeaconDecoder.MICROSOFT && m.bytes.isNotEmpty()) {
                return when (m.bytes[0].toInt() and 0xFF) {
                    0x01 -> Hint("Windows device", "Microsoft beacon scenario 0x01", true)
                    0x03 -> Hint("Microsoft Swift Pair", "Microsoft beacon scenario 0x03", true)
                    else -> null
                }
            }
        }
        for (s in a.serviceData) {
            when (AdParser.short16(s.uuid)) {
                0xFE2C -> return Hint("Google Fast Pair", "service data 0xFE2C", true)
                0xFEAA -> BeaconDecoder.eddystone(s.bytes)?.let { return Hint(it.format, "service data 0xFEAA", false) }
            }
        }
        return null
    }

    private fun appearance(a: BleAdvReading): Pair<String, String>? {
        val s = AdParser.parse(a.rawBytes).structures.firstOrNull { it.type == 0x19 && it.data.size >= 2 } ?: return null
        val value = AdParser.u16le(s.data, 0)
        val category = AdParser.appearanceCategory(value) ?: return null
        return category to "Appearance 0x%04X".format(value)
    }

    private fun service(a: BleAdvReading): Hint? {
        val uuids = (a.serviceData.map { it.uuid } + a.serviceUuids).mapNotNull { AdParser.short16(it) }.distinct()
        for (u in uuids) {
            val e = Uuid16Names.of(u) ?: continue
            val hex = "0x%04X".format(u)
            return if (e.member) Hint("${e.name} ($hex)", "service UUID $hex assigned to ${e.name}", true)
            else Hint("${e.name} service", "service UUID $hex", false)
        }
        return null
    }

    /** `BluetoothClass.Device.Major` value → name; null for unknown or none. */
    fun majorClassLabel(major: Int?): String? = when (major) {
        0x0100 -> "Computer"
        0x0200 -> "Phone"
        0x0300 -> "Network device"
        0x0400 -> "Audio/video device"
        0x0500 -> "Peripheral"
        0x0600 -> "Imaging device"
        0x0700 -> "Wearable"
        0x0800 -> "Toy"
        0x0900 -> "Health device"
        else -> null
    }
}
