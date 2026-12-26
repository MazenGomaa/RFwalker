package com.rfwalker.core.capability

/** Which tab or group a feature belongs to (Settings > Phone capabilities groups by it). */
enum class Area(val title: String) { CELLULAR("Cellular"), WIFI("Wi-Fi"), BLUETOOTH("Bluetooth"), GNSS("GNSS"), OTHER("Other") }

/** TAB = a whole bottom tab; CUTTABLE = a page, button or source that is cut; INFO = shown only, never cuts anything. */
enum class FeatureKind { TAB, CUTTABLE, INFO }

/**
 * Everything the first-install capability check decides (design 2026-12-02 section 4). [id] is stored with overrides,
 * so it never changes once shipped. A child is on only while its [parent] is on.
 */
enum class Feature(val id: String, val title: String, val area: Area, val kind: FeatureKind, val parent: Feature?) {
    CELLULAR("cellular", "Cellular", Area.CELLULAR, FeatureKind.TAB, null),
    DUAL_SIM("dual_sim", "Two SIM slots", Area.CELLULAR, FeatureKind.INFO, CELLULAR),
    WIFI("wifi", "Wi-Fi", Area.WIFI, FeatureKind.TAB, null),
    WIFI_5GHZ("wifi_5ghz", "5 GHz band", Area.WIFI, FeatureKind.INFO, WIFI),
    WIFI_6GHZ("wifi_6ghz", "6 GHz band", Area.WIFI, FeatureKind.INFO, WIFI),
    WIFI_RTT("wifi_rtt", "Wi-Fi RTT (Measure distance)", Area.WIFI, FeatureKind.CUTTABLE, WIFI),
    WIFI_DIRECT("wifi_direct", "Wi-Fi Direct", Area.WIFI, FeatureKind.CUTTABLE, WIFI),
    WIFI_AWARE("wifi_aware", "Wi-Fi Aware", Area.WIFI, FeatureKind.INFO, WIFI),
    BLUETOOTH("bluetooth", "Bluetooth", Area.BLUETOOTH, FeatureKind.TAB, null),
    BLE_SCAN("ble_scan", "Bluetooth LE scan", Area.BLUETOOTH, FeatureKind.CUTTABLE, BLUETOOTH),
    BLE_EXTENDED_SCAN("ble_extended", "Extended BLE scan", Area.BLUETOOTH, FeatureKind.CUTTABLE, BLE_SCAN),
    BLE_2M_PHY("ble_2m", "LE 2M PHY", Area.BLUETOOTH, FeatureKind.INFO, BLE_SCAN),
    BLE_CODED_PHY("ble_coded", "LE Coded PHY", Area.BLUETOOTH, FeatureKind.INFO, BLE_SCAN),
    BLE_LE_AUDIO("ble_le_audio", "LE Audio", Area.BLUETOOTH, FeatureKind.INFO, BLUETOOTH),
    BT_CLASSIC("bt_classic", "Classic Bluetooth (Scan classic, Paired)", Area.BLUETOOTH, FeatureKind.CUTTABLE, BLUETOOTH),
    GNSS("gnss", "GNSS", Area.GNSS, FeatureKind.TAB, null),
    GNSS_MEASUREMENTS("gnss_measurements", "GNSS raw measurements", Area.GNSS, FeatureKind.CUTTABLE, GNSS),
    GNSS_NAV_MESSAGES("gnss_nav", "GNSS navigation messages", Area.GNSS, FeatureKind.CUTTABLE, GNSS),
    GNSS_ANTENNA_INFO("gnss_antenna", "GNSS antenna info", Area.GNSS, FeatureKind.INFO, GNSS),
    USB_HOST("usb_host", "USB host (tinySA)", Area.OTHER, FeatureKind.INFO, null),
    ;

    companion object {
        fun byId(id: String): Feature? = entries.firstOrNull { it.id == id }
    }
}

/** Probe answer keys: the exact public API each answer came from. Stored in the report, shown in the UI. */
object ProbeKeys {
    const val SDK = "Build.VERSION.SDK_INT"
    const val PM_TELEPHONY = "PackageManager FEATURE_TELEPHONY"
    const val PM_TELEPHONY_RADIO_ACCESS = "PackageManager FEATURE_TELEPHONY_RADIO_ACCESS"
    const val PM_WIFI = "PackageManager FEATURE_WIFI"
    const val PM_WIFI_RTT = "PackageManager FEATURE_WIFI_RTT"
    const val PM_WIFI_DIRECT = "PackageManager FEATURE_WIFI_DIRECT"
    const val PM_WIFI_AWARE = "PackageManager FEATURE_WIFI_AWARE"
    const val PM_BLUETOOTH = "PackageManager FEATURE_BLUETOOTH"
    const val PM_BLUETOOTH_LE = "PackageManager FEATURE_BLUETOOTH_LE"
    const val PM_LOCATION_GPS = "PackageManager FEATURE_LOCATION_GPS"
    const val PM_USB_HOST = "PackageManager FEATURE_USB_HOST"
    const val TM_SUPPORTED_MODEMS = "TelephonyManager.getSupportedModemCount()"
    const val TM_ACTIVE_MODEMS = "TelephonyManager.getActiveModemCount()"
    const val WM_5GHZ = "WifiManager.is5GHzBandSupported()"
    const val WM_6GHZ = "WifiManager.is6GHzBandSupported()"
    const val WM_STANDARD_11BE = "WifiManager.isWifiStandardSupported(WIFI_STANDARD_11BE)"
    const val BT_ADAPTER_STATE = "BluetoothAdapter.getState()"
    const val BT_EXTENDED_ADV = "BluetoothAdapter.isLeExtendedAdvertisingSupported()"
    const val BT_2M_PHY = "BluetoothAdapter.isLe2MPhySupported()"
    const val BT_CODED_PHY = "BluetoothAdapter.isLeCodedPhySupported()"
    const val BT_LE_AUDIO = "BluetoothAdapter.isLeAudioSupported()"
    const val GNSS_MEASUREMENTS = "GnssCapabilities.hasMeasurements()"
    const val GNSS_NAV_MESSAGES = "GnssCapabilities.hasNavigationMessages()"
    const val GNSS_ANTENNA_INFO = "GnssCapabilities.hasAntennaInfo()"
    const val GNSS_HW_MODEL = "LocationManager.getGnssHardwareModelName()"
    const val GNSS_HW_YEAR = "LocationManager.getGnssYearOfHardware()"
}

/** One probe answer, raw. Never interpreted in place: [CapabilityRules] decides from it. */
sealed interface ProbeValue {
    data class Bool(val v: Boolean) : ProbeValue
    data class Num(val v: Long) : ProbeValue
    data class Text(val v: String) : ProbeValue
    /** Below the API level, needs a permission the app does not have, Bluetooth off, … */
    data class NotCheckable(val reason: String) : ProbeValue
    data class Threw(val message: String) : ProbeValue

    fun label(): String = when (this) {
        is Bool -> v.toString()
        is Num -> v.toString()
        is Text -> v
        is NotCheckable -> "not checked: $reason"
        is Threw -> "error: $message"
    }
}

typealias ProbeAnswers = Map<String, ProbeValue>
