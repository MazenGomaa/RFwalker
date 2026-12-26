package com.rfwalker.core.capability

import com.rfwalker.core.capability.ProbeKeys as K

/**
 * [supported] null = could not be checked; such a feature stays on (a check never cuts on a guess).
 * [reason] is one line for the UI; [keys] are the probe answers it came from.
 */
data class Decision(val supported: Boolean?, val reason: String, val keys: List<String>)

/** Turns raw probe answers into one [Decision] per [Feature]. Pure; recomputed from the stored answers every start. */
object CapabilityRules {
    /** BluetoothStatusCodes values (android.jar, android-36) that isLeAudioSupported() can return. */
    private val BT_STATUS_NAMES = mapOf(
        1L to "ERROR_BLUETOOTH_NOT_ENABLED",
        2L to "ERROR_BLUETOOTH_NOT_ALLOWED",
        6L to "ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION",
        9L to "ERROR_PROFILE_SERVICE_NOT_BOUND",
        10L to "FEATURE_SUPPORTED",
        11L to "FEATURE_NOT_SUPPORTED",
        30L to "FEATURE_NOT_CONFIGURED",
        Int.MAX_VALUE.toLong() to "ERROR_UNKNOWN",
    )
    private const val FEATURE_SUPPORTED = 10L
    private const val FEATURE_NOT_SUPPORTED = 11L

    fun decide(a: ProbeAnswers): Map<Feature, Decision> = Feature.entries.associateWith { f ->
        when (f) {
            Feature.CELLULAR -> {
                val sdk = (a[K.SDK] as? ProbeValue.Num)?.v
                if (sdk != null && sdk >= 33) bool(a, K.PM_TELEPHONY_RADIO_ACCESS) else bool(a, K.PM_TELEPHONY)
            }
            Feature.DUAL_SIM -> num(a, K.TM_SUPPORTED_MODEMS) { it >= 2 }
            Feature.WIFI -> bool(a, K.PM_WIFI)
            Feature.WIFI_5GHZ -> bool(a, K.WM_5GHZ)
            Feature.WIFI_6GHZ -> bool(a, K.WM_6GHZ)
            Feature.WIFI_RTT -> bool(a, K.PM_WIFI_RTT)
            Feature.WIFI_DIRECT -> bool(a, K.PM_WIFI_DIRECT)
            Feature.WIFI_AWARE -> bool(a, K.PM_WIFI_AWARE)
            Feature.BLUETOOTH -> any(a, K.PM_BLUETOOTH, K.PM_BLUETOOTH_LE)
            Feature.BLE_SCAN -> bool(a, K.PM_BLUETOOTH_LE)
            Feature.BLE_EXTENDED_SCAN -> bool(a, K.BT_EXTENDED_ADV)
            Feature.BLE_2M_PHY -> bool(a, K.BT_2M_PHY)
            Feature.BLE_CODED_PHY -> bool(a, K.BT_CODED_PHY)
            Feature.BLE_LE_AUDIO -> leAudio(a)
            Feature.BT_CLASSIC -> bool(a, K.PM_BLUETOOTH)
            Feature.GNSS -> bool(a, K.PM_LOCATION_GPS)
            Feature.GNSS_MEASUREMENTS -> bool(a, K.GNSS_MEASUREMENTS)
            Feature.GNSS_NAV_MESSAGES -> bool(a, K.GNSS_NAV_MESSAGES)
            Feature.GNSS_ANTENNA_INFO -> bool(a, K.GNSS_ANTENNA_INFO)
            Feature.USB_HOST -> bool(a, K.PM_USB_HOST)
        }
    }

    private fun notCheckable(key: String, v: ProbeValue?) = Decision(
        null,
        when (v) {
            null -> "not checked: no answer for $key"
            is ProbeValue.NotCheckable -> "not checked: ${v.reason}"
            is ProbeValue.Threw -> "not checked: $key failed (${v.message})"
            else -> "not checked: unexpected answer ${v.label()} for $key"
        },
        listOf(key),
    )

    private fun bool(a: ProbeAnswers, key: String): Decision = when (val v = a[key]) {
        is ProbeValue.Bool -> Decision(v.v, "$key = ${v.v}", listOf(key))
        else -> notCheckable(key, v)
    }

    private fun num(a: ProbeAnswers, key: String, ok: (Long) -> Boolean): Decision = when (val v = a[key]) {
        is ProbeValue.Num -> Decision(ok(v.v), "$key = ${v.v}", listOf(key))
        else -> notCheckable(key, v)
    }

    /** Only FEATURE_SUPPORTED / FEATURE_NOT_SUPPORTED answer the question; any other status code is not checkable. */
    private fun leAudio(a: ProbeAnswers): Decision {
        val key = K.BT_LE_AUDIO
        val v = a[key] as? ProbeValue.Num ?: return notCheckable(key, a[key])
        val text = BT_STATUS_NAMES[v.v]?.let { "$key = ${v.v} ($it)" } ?: "$key = ${v.v}"
        return when (v.v) {
            FEATURE_SUPPORTED -> Decision(true, text, listOf(key))
            FEATURE_NOT_SUPPORTED -> Decision(false, text, listOf(key))
            else -> Decision(null, "not checked: $text", listOf(key))
        }
    }

    /** Supported if any key is true; unsupported only if every key is false; otherwise not checkable. */
    private fun any(a: ProbeAnswers, vararg keys: String): Decision {
        val ds = keys.map { bool(a, it) }
        val keyList = keys.toList()
        return when {
            ds.any { it.supported == true } -> Decision(true, ds.first { it.supported == true }.reason, keyList)
            ds.all { it.supported == false } -> Decision(false, ds.joinToString(", ") { it.reason }, keyList)
            else -> Decision(null, ds.first { it.supported == null }.reason, keyList)
        }
    }
}
