package com.rfwalker.core.ble

/** A starred BLE device as stored: address (upper case), name and address kind as seen when starred (display only). */
data class StarredBle(val address: String, val name: String?, val kind: BleAddressKind?)

/**
 * Starred BLE devices as stored in DataStore: one string per device, "ADDRESS\u0001name\u0001KIND" (name as seen when
 * starred, empty = none; KIND = [BleAddressKind] enum name, empty = not known). Older entries are "ADDRESS\u0001name"
 * or a bare address and still decode (no kind). Addresses are upper case.
 */
object BleStars {
    private const val SEP = '\u0001'

    fun encode(address: String, name: String?, kind: BleAddressKind?): String =
        address.uppercase() + SEP + (name ?: "") + SEP + (kind?.name ?: "")

    fun decodeOne(s: String): StarredBle {
        val parts = s.split(SEP)
        val kind = parts.getOrNull(2)?.let { k -> BleAddressKind.entries.firstOrNull { it.name == k } }
        return StarredBle(parts[0].uppercase(), parts.getOrNull(1)?.ifEmpty { null }, kind)
    }

    /** Every entry, sorted by name (unnamed last) then address. */
    fun decodeAll(stored: Set<String>): List<StarredBle> =
        stored.map(::decodeOne).sortedWith(compareBy<StarredBle, String?>(nullsLast()) { it.name }.thenBy { it.address })

    /** Address → name, for the callers that only need those. */
    fun decode(stored: Set<String>): Map<String, String?> = stored.map(::decodeOne).associate { it.address to it.name }

    /** [stored] without any entry for [address], whatever name it was saved with. */
    fun without(stored: Set<String>, address: String): Set<String> =
        stored.filterNot { it.substringBefore(SEP).equals(address, ignoreCase = true) }.toSet()
}

/** Order of the Devices list. */
object BleOrder {
    /** Starred devices first, each group keeping its incoming order (stable). Addresses compare case-insensitively. */
    fun starredFirst(devices: List<BleDevice>, starred: Set<String>): List<BleDevice> {
        if (starred.isEmpty()) return devices
        val wanted = starred.map { it.uppercase() }.toSet()
        val (top, rest) = devices.partition { it.address.uppercase() in wanted }
        return top + rest
    }
}
