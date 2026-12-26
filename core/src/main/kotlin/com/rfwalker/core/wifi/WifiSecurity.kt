package com.rfwalker.core.wifi

enum class WifiSecurity(val label: String) {
    OPEN("Open"), OWE("OWE"), WEP("WEP"), WPA("WPA"), WPA2("WPA2"), WPA3("WPA3"),
    WPA2_WPA3("WPA2/WPA3"), ENTERPRISE("Enterprise"), UNKNOWN("—"),
}

/** Parses the ScanResult capabilities string, e.g. "[WPA2-PSK-CCMP][RSN-SAE-CCMP][ESS]". */
object WifiSecurityParser {
    fun parse(capabilities: String): WifiSecurity {
        val c = capabilities.uppercase()
        if (c.isBlank()) return WifiSecurity.UNKNOWN
        val enterprise = "EAP" in c || "-802.1X" in c
        val sae = "SAE" in c
        val psk = "PSK" in c
        return when {
            enterprise -> WifiSecurity.ENTERPRISE
            sae && psk -> WifiSecurity.WPA2_WPA3
            sae -> WifiSecurity.WPA3
            "OWE" in c && "OWE_TRANSITION" !in c -> WifiSecurity.OWE
            psk && ("WPA2" in c || "RSN" in c) -> WifiSecurity.WPA2
            psk && "WPA-" in c -> WifiSecurity.WPA
            "WEP" in c -> WifiSecurity.WEP
            "WPA2" in c || "RSN" in c -> WifiSecurity.WPA2
            "WPA" in c -> WifiSecurity.WPA
            else -> WifiSecurity.OPEN
        }
    }
}

/** Display name for `WifiInfo.SECURITY_TYPE_*` (from `ScanResult.getSecurityTypes()` and `WifiInfo.getCurrentSecurityType()`). */
fun securityTypeLabel(code: Int): String = when (code) {
    -1 -> "—"
    0 -> "Open"
    1 -> "WEP"
    2 -> "WPA2-Personal (PSK)"
    3 -> "Enterprise (EAP)"
    4 -> "WPA3-Personal (SAE)"
    5 -> "WPA3-Enterprise 192-bit"
    6 -> "Enhanced Open (OWE)"
    7 -> "WAPI-PSK"
    8 -> "WAPI-Certificate"
    9 -> "WPA3-Enterprise"
    10 -> "OSEN"
    11 -> "Passpoint R1/R2"
    12 -> "Passpoint R3"
    13 -> "DPP (Easy Connect)"
    else -> "type $code"
}

/** Display name for `ScanResult.WIFI_STANDARD_*` (android.jar: 7 = 11AD, 8 = 11BE; checked 2026-11-05). */
fun wifiStandardLabel(code: Int): String = when (code) {
    1 -> "Legacy"
    4 -> "Wi-Fi 4 (n)"
    5 -> "Wi-Fi 5 (ac)"
    6 -> "Wi-Fi 6 (ax)"
    7 -> "WiGig (ad)"
    8 -> "Wi-Fi 7 (be)"
    else -> "—"
}
