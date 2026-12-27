package com.rfwalker.core.capability

import com.rfwalker.core.capability.ProbeKeys as K
import com.rfwalker.core.format.Plural

/**
 * Plain words for the first-run and Settings capability screens (design 2026-12-03 section 4.1). UI text only:
 * [Feature.id] and [Feature.title] stay unchanged, and the raw evidence is still [Decision.reason].
 */
object FeatureText {
    fun title(f: Feature): String = when (f) {
        Feature.CELLULAR -> "Cellular measurements"
        Feature.DUAL_SIM -> "Two SIM slots"
        Feature.WIFI -> "Wi-Fi scan"
        Feature.WIFI_5GHZ -> "5 GHz band"
        Feature.WIFI_6GHZ -> "6 GHz band"
        Feature.WIFI_RTT -> "Measure distance (RTT)"
        Feature.WIFI_DIRECT -> "Wi-Fi Direct"
        Feature.WIFI_AWARE -> "Wi-Fi Aware"
        Feature.BLUETOOTH -> "Bluetooth"
        Feature.BLE_SCAN -> "LE scan"
        Feature.BLE_EXTENDED_SCAN -> "Extended scan"
        Feature.BLE_2M_PHY -> "2M PHY (faster LE)"
        Feature.BLE_CODED_PHY -> "Coded PHY (long-range LE)"
        Feature.BLE_LE_AUDIO -> "LE Audio"
        Feature.BT_CLASSIC -> "Classic Bluetooth"
        Feature.GNSS -> "GNSS"
        Feature.GNSS_MEASUREMENTS -> "Raw measurements"
        Feature.GNSS_NAV_MESSAGES -> "Navigation messages"
        Feature.GNSS_ANTENNA_INFO -> "Antenna info"
        Feature.USB_HOST -> "USB host (for tinySA)"
    }

    fun meaning(f: Feature): String = when (f) {
        Feature.CELLULAR -> "Signal and cell info for each SIM."
        Feature.DUAL_SIM -> "The phone has modems for two SIMs."
        Feature.WIFI -> "Lists nearby Wi-Fi networks and their signal."
        Feature.WIFI_5GHZ -> "Can see and use 5 GHz Wi-Fi networks."
        Feature.WIFI_6GHZ -> "Can see and use 6 GHz (Wi-Fi 6E and 7) networks."
        Feature.WIFI_RTT -> "Measures the distance to Wi-Fi access points that support it."
        Feature.WIFI_DIRECT -> "Finds nearby devices for direct Wi-Fi links (TVs, printers, phones)."
        Feature.WIFI_AWARE -> "Finds nearby devices without an access point. RF Walker shows it only as information."
        Feature.BLUETOOTH -> "The phone has a Bluetooth radio."
        Feature.BLE_SCAN -> "Finds nearby Bluetooth Low Energy devices."
        Feature.BLE_EXTENDED_SCAN -> "Sees Bluetooth 5 extended adverts."
        Feature.BLE_2M_PHY -> "Bluetooth 5 high-speed LE mode."
        Feature.BLE_CODED_PHY -> "Bluetooth 5 long-range LE mode."
        Feature.BLE_LE_AUDIO -> "Bluetooth LE Audio, used by newer earbuds and hearing aids."
        Feature.BT_CLASSIC -> "Older Bluetooth: Scan classic and the Paired page."
        Feature.GNSS -> "Satellite positioning (GPS, Galileo, BeiDou, GLONASS)."
        Feature.GNSS_MEASUREMENTS -> "Raw signal data per satellite (Measurements page)."
        Feature.GNSS_NAV_MESSAGES -> "Decoded satellite navigation messages (Messages page)."
        Feature.GNSS_ANTENNA_INFO -> "Where the GNSS antenna sits in the phone."
        Feature.USB_HOST -> "Can drive USB devices such as the tinySA spectrum analyzer."
    }

    /** Raw value shown at the right of a row, or null. Only the SIM slot count has one. */
    fun value(f: Feature, a: ProbeAnswers): String? {
        if (f != Feature.DUAL_SIM) return null
        val slots = (a[K.TM_SUPPORTED_MODEMS] as? ProbeValue.Num)?.v ?: return null
        val active = (a[K.TM_ACTIVE_MODEMS] as? ProbeValue.Num)?.v
        val slotText = Plural.of(slots, "slot")
        return if (active == null) slotText else "$slotText, ${Plural.of(active, "modem")} active"
    }

    /** GNSS chip name plus "(year)" when known, for the GNSS heading; null when the model is missing or blank. */
    fun gnssChip(a: ProbeAnswers): String? {
        val model = (a[K.GNSS_HW_MODEL] as? ProbeValue.Text)?.v?.trim()
        if (model.isNullOrEmpty()) return null
        val year = (a[K.GNSS_HW_YEAR] as? ProbeValue.Num)?.v
        return if (year == null) model else "$model ($year)"
    }
}
