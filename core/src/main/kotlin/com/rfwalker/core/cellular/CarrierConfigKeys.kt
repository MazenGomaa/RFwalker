package com.rfwalker.core.cellular

/**
 * The public `CarrierConfigManager` keys the SIM chip shows (owner choice, build 11). The strings equal the platform
 * constants (checked by an `:app` unit test). LTE RSRP bar thresholds are not public, so they are not here.
 */
object CarrierConfigKeys {
    data class Key(val key: String, val label: String)

    const val NR_AVAILABILITIES = "carrier_nr_availabilities_int_array"

    val all: List<Key> = listOf(
        Key("carrier_volte_available_bool", "VoLTE available"),
        Key("carrier_wfc_ims_available_bool", "Wi-Fi calling available"),
        Key("carrier_vt_available_bool", "Video calling available"),
        Key("carrier_cross_sim_ims_available_bool", "Backup calling (cross-SIM)"),
        Key("supports_call_composer_bool", "Call composer"),
        Key("carrier_supports_ss_over_ut_bool", "Call settings over UT"),
        Key("editable_enhanced_4g_lte_bool", "VoLTE switch editable"),
        Key(NR_AVAILABILITIES, "5G modes allowed"),
        Key("5g_nr_ssrsrp_thresholds_int_array", "5G SS-RSRP bar thresholds (dBm)"),
        Key("5g_nr_ssrsrq_thresholds_int_array", "5G SS-RSRQ bar thresholds (dB)"),
        Key("5g_nr_sssinr_thresholds_int_array", "5G SS-SINR bar thresholds (dB)"),
        Key("lte_rsrq_thresholds_int_array", "LTE RSRQ bar thresholds (dB)"),
        Key("lte_rssnr_thresholds_int_array", "LTE RSSNR bar thresholds (dB)"),
        Key("show_4g_for_lte_data_icon_bool", "Show 4G instead of LTE"),
        Key("show_4g_for_3g_data_icon_bool", "Show 4G for 3G"),
        Key("carrier_name_override_bool", "Carrier name override"),
        Key("carrier_name_string", "Carrier name (config)"),
        Key("carrier_config_version_string", "Config version"),
        Key("carrier_config_applied_bool", "Carrier config applied"),
    )

    fun labelOf(key: String): String = all.firstOrNull { it.key == key }?.label ?: key

    /** Display text for a raw value: 5G modes are decoded ("[1, 2]" → "NSA, SA"), everything else is shown raw. */
    fun label(key: String, raw: String): String {
        if (key != NR_AVAILABILITIES) return raw
        val codes = raw.trim('[', ']').split(',').mapNotNull { it.trim().toIntOrNull() }
        if (codes.isEmpty()) return "none"
        return codes.joinToString(", ") { when (it) { 1 -> "NSA"; 2 -> "SA"; else -> "code $it" } }
    }
}

/** Raw `PersistableBundle` values as text, arrays as "[a, b]". Null when the key is absent. */
object ConfigValues {
    fun format(v: Any?): String? = when (v) {
        null -> null
        is IntArray -> v.joinToString(", ", "[", "]")
        is LongArray -> v.joinToString(", ", "[", "]")
        is DoubleArray -> v.joinToString(", ", "[", "]")
        is BooleanArray -> v.joinToString(", ", "[", "]")
        is Array<*> -> v.joinToString(", ", "[", "]")
        else -> v.toString()
    }
}
