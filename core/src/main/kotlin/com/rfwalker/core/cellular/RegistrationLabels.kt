package com.rfwalker.core.cellular

/** Text for the `ServiceState` / `NetworkRegistrationInfo` codes. An unknown code shows as "code N", never a guess. */
object RegistrationLabels {
    private fun code(v: Int) = "code $v"

    fun serviceState(v: Int?): String = when (v) {
        null -> "—"
        0 -> "In service"
        1 -> "Out of service"
        2 -> "Emergency calls only"
        3 -> "Radio off"
        else -> code(v)
    }

    fun domain(v: Int): String = when (v) {
        0 -> "unknown"
        1 -> "CS (voice)"
        2 -> "PS (data)"
        3 -> "CS + PS"
        else -> code(v)
    }

    fun transport(v: Int): String = when (v) {
        1 -> "Cellular (WWAN)"
        2 -> "Wi-Fi calling (WLAN)"
        else -> code(v)
    }

    private fun service(v: Int): String = when (v) {
        1 -> "voice"
        2 -> "data"
        3 -> "SMS"
        4 -> "video"
        5 -> "emergency"
        6 -> "MMS"
        else -> code(v)
    }

    fun services(v: List<Int>): String = if (v.isEmpty()) "none" else v.joinToString(", ") { service(it) }

    /** `TelephonyManager.NETWORK_TYPE_*`. 19 is LTE_CA (hidden constant, but some modems report it). */
    fun technology(v: Int?): String = when (v) {
        null -> "—"
        0 -> "unknown"
        1 -> "GPRS"
        2 -> "EDGE"
        3 -> "UMTS"
        4 -> "CDMA"
        5 -> "EVDO rev 0"
        6 -> "EVDO rev A"
        7 -> "1xRTT"
        8 -> "HSDPA"
        9 -> "HSUPA"
        10 -> "HSPA"
        11 -> "iDEN"
        12 -> "EVDO rev B"
        13 -> "LTE"
        14 -> "eHRPD"
        15 -> "HSPA+"
        16 -> "GSM"
        17 -> "TD-SCDMA"
        18 -> "IWLAN"
        19 -> "LTE CA"
        20 -> "NR"
        else -> code(v)
    }

    fun duplex(v: Int): String = when (v) {
        0 -> "unknown"
        1 -> "FDD"
        2 -> "TDD"
        else -> code(v)
    }
}

/** Raw-value checks for `ServiceState` getters. */
object ServiceValues {
    /** `getChannelNumber()`: negative or `UNAVAILABLE` → null. */
    fun channelNumber(raw: Int): Int? = raw.takeIf { it >= 0 && it != Unavailable.INT }

    /** `getCellBandwidths()`: only positive kHz values that are not `UNAVAILABLE`. */
    fun cellBandwidthsKhz(raw: IntArray?): List<Int> =
        raw?.filter { it > 0 && it != Unavailable.INT }.orEmpty()
}
