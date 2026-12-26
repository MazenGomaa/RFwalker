package com.rfwalker.app.radio.cellular

import android.content.pm.PackageManager
import android.telephony.CarrierConfigManager
import com.rfwalker.core.cellular.CarrierConfigKeys
import com.rfwalker.core.cellular.CellularInfoLabels
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `:core` keeps the carrier config keys and telephony feature names as plain strings (it has no Android classes).
 * These platform constants are compile-time strings, so the JVM test can check that no string has a typo.
 */
class PlatformConstantsTest {
    @Test fun carrierConfigKeysMatchThePlatform() {
        val platform = listOf(
            CarrierConfigManager.KEY_CARRIER_VOLTE_AVAILABLE_BOOL,
            CarrierConfigManager.KEY_CARRIER_WFC_IMS_AVAILABLE_BOOL,
            CarrierConfigManager.KEY_CARRIER_VT_AVAILABLE_BOOL,
            CarrierConfigManager.KEY_CARRIER_CROSS_SIM_IMS_AVAILABLE_BOOL,
            CarrierConfigManager.KEY_SUPPORTS_CALL_COMPOSER_BOOL,
            CarrierConfigManager.KEY_CARRIER_SUPPORTS_SS_OVER_UT_BOOL,
            CarrierConfigManager.KEY_EDITABLE_ENHANCED_4G_LTE_BOOL,
            CarrierConfigManager.KEY_CARRIER_NR_AVAILABILITIES_INT_ARRAY,
            CarrierConfigManager.KEY_5G_NR_SSRSRP_THRESHOLDS_INT_ARRAY,
            CarrierConfigManager.KEY_5G_NR_SSRSRQ_THRESHOLDS_INT_ARRAY,
            CarrierConfigManager.KEY_5G_NR_SSSINR_THRESHOLDS_INT_ARRAY,
            CarrierConfigManager.KEY_LTE_RSRQ_THRESHOLDS_INT_ARRAY,
            CarrierConfigManager.KEY_LTE_RSSNR_THRESHOLDS_INT_ARRAY,
            CarrierConfigManager.KEY_SHOW_4G_FOR_LTE_DATA_ICON_BOOL,
            CarrierConfigManager.KEY_SHOW_4G_FOR_3G_DATA_ICON_BOOL,
            CarrierConfigManager.KEY_CARRIER_NAME_OVERRIDE_BOOL,
            CarrierConfigManager.KEY_CARRIER_NAME_STRING,
            CarrierConfigManager.KEY_CARRIER_CONFIG_VERSION_STRING,
            CarrierConfigManager.KEY_CARRIER_CONFIG_APPLIED_BOOL,
        )
        assertEquals(platform, CarrierConfigKeys.all.map { it.key })
    }

    @Test fun rttFailureCodesMatchThePlatform() {
        val s = com.rfwalker.core.wifi.RttStats
        assertEquals("failed", s.failureLabel(android.net.wifi.rtt.RangingResultCallback.STATUS_CODE_FAIL))
        assertEquals("Wi-Fi RTT is not available now",
            s.failureLabel(android.net.wifi.rtt.RangingResultCallback.STATUS_CODE_FAIL_RTT_NOT_AVAILABLE))
    }

    @Test fun bluetoothLabelCodesMatchThePlatform() {
        val l = com.rfwalker.core.ble.BtLabels
        assertEquals("insufficient authentication", l.gattStatus(android.bluetooth.BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION))
        assertEquals("insufficient authorization", l.gattStatus(android.bluetooth.BluetoothGatt.GATT_INSUFFICIENT_AUTHORIZATION))
        assertEquals("insufficient encryption", l.gattStatus(android.bluetooth.BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION))
        assertEquals("read not permitted", l.gattStatus(android.bluetooth.BluetoothGatt.GATT_READ_NOT_PERMITTED))
        assertEquals("congested", l.gattStatus(android.bluetooth.BluetoothGatt.GATT_CONNECTION_CONGESTED))
        assertEquals("failure", l.gattStatus(android.bluetooth.BluetoothGatt.GATT_FAILURE))
        assertEquals("connection timeout", l.connectionStatus(android.bluetooth.BluetoothGatt.GATT_CONNECTION_TIMEOUT))
        assertEquals("supported", l.featureStatus(android.bluetooth.BluetoothStatusCodes.FEATURE_SUPPORTED))
        assertEquals("not supported", l.featureStatus(android.bluetooth.BluetoothStatusCodes.FEATURE_NOT_SUPPORTED))
        assertEquals("not configured", l.featureStatus(android.bluetooth.BluetoothStatusCodes.FEATURE_NOT_CONFIGURED))
        assertEquals("LE Audio", l.profileName(android.bluetooth.BluetoothProfile.LE_AUDIO))
        assertEquals("Hearing aid", l.profileName(android.bluetooth.BluetoothProfile.HEARING_AID))
        assertEquals("HAP client", l.profileName(android.bluetooth.BluetoothProfile.HAP_CLIENT))
        assertEquals("CSIP set coordinator", l.profileName(android.bluetooth.BluetoothProfile.CSIP_SET_COORDINATOR))
        assertEquals("HID device", l.profileName(android.bluetooth.BluetoothProfile.HID_DEVICE))
        assertEquals("on", l.adapterState(android.bluetooth.BluetoothAdapter.STATE_ON))
        assertEquals("connectable + discoverable", l.scanMode(android.bluetooth.BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE))
        assertEquals("bonding", l.bondState(android.bluetooth.BluetoothDevice.BOND_BONDING))
        assertEquals(listOf("notify"), l.charProperties(android.bluetooth.BluetoothGattCharacteristic.PROPERTY_NOTIFY))
        assertEquals(listOf("indicate"), l.charProperties(android.bluetooth.BluetoothGattCharacteristic.PROPERTY_INDICATE))
        assertEquals("LE Coded", l.phy(android.bluetooth.BluetoothDevice.PHY_LE_CODED))
    }

    @Test fun gnssConstellationCodesMatchThePlatform() {
        assertEquals(android.location.GnssStatus.CONSTELLATION_UNKNOWN, com.rfwalker.core.model.Constellation.UNKNOWN.code)
        assertEquals(android.location.GnssStatus.CONSTELLATION_GPS, com.rfwalker.core.model.Constellation.GPS.code)
        assertEquals(android.location.GnssStatus.CONSTELLATION_SBAS, com.rfwalker.core.model.Constellation.SBAS.code)
        assertEquals(android.location.GnssStatus.CONSTELLATION_GLONASS, com.rfwalker.core.model.Constellation.GLONASS.code)
        assertEquals(android.location.GnssStatus.CONSTELLATION_QZSS, com.rfwalker.core.model.Constellation.QZSS.code)
        assertEquals(android.location.GnssStatus.CONSTELLATION_BEIDOU, com.rfwalker.core.model.Constellation.BEIDOU.code)
        assertEquals(android.location.GnssStatus.CONSTELLATION_GALILEO, com.rfwalker.core.model.Constellation.GALILEO.code)
        assertEquals(android.location.GnssStatus.CONSTELLATION_IRNSS, com.rfwalker.core.model.Constellation.IRNSS.code)
        assertEquals(8, com.rfwalker.core.model.Constellation.entries.size)
    }

    @Test fun powerSaveLocationModesMatchThePlatform() {
        val n = com.rfwalker.core.survey.PowerSaveNote
        assertEquals(android.os.PowerManager.LOCATION_MODE_NO_CHANGE, n.MODE_NO_CHANGE)
        assertEquals(android.os.PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF, n.MODE_GPS_DISABLED_WHEN_SCREEN_OFF)
        assertEquals(android.os.PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF, n.MODE_ALL_DISABLED_WHEN_SCREEN_OFF)
        assertEquals(android.os.PowerManager.LOCATION_MODE_FOREGROUND_ONLY, n.MODE_FOREGROUND_ONLY)
        assertEquals(
            android.os.PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF, n.MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF,
        )
    }

    @Test fun gnssMeasurementBitsMatchThePlatform() {
        val l = com.rfwalker.core.gnss.GnssRawLabels
        val m = android.location.GnssMeasurement::class.java
        fun p(name: String) = m.getField(name).getInt(null)
        val pairs = listOf(
            "STATE_CODE_LOCK" to l.STATE_CODE_LOCK, "STATE_BIT_SYNC" to l.STATE_BIT_SYNC,
            "STATE_SUBFRAME_SYNC" to l.STATE_SUBFRAME_SYNC, "STATE_TOW_DECODED" to l.STATE_TOW_DECODED,
            "STATE_MSEC_AMBIGUOUS" to l.STATE_MSEC_AMBIGUOUS, "STATE_SYMBOL_SYNC" to l.STATE_SYMBOL_SYNC,
            "STATE_GLO_STRING_SYNC" to l.STATE_GLO_STRING_SYNC, "STATE_GLO_TOD_DECODED" to l.STATE_GLO_TOD_DECODED,
            "STATE_BDS_D2_BIT_SYNC" to l.STATE_BDS_D2_BIT_SYNC, "STATE_BDS_D2_SUBFRAME_SYNC" to l.STATE_BDS_D2_SUBFRAME_SYNC,
            "STATE_GAL_E1BC_CODE_LOCK" to l.STATE_GAL_E1BC_CODE_LOCK, "STATE_GAL_E1C_2ND_CODE_LOCK" to l.STATE_GAL_E1C_2ND_CODE_LOCK,
            "STATE_GAL_E1B_PAGE_SYNC" to l.STATE_GAL_E1B_PAGE_SYNC, "STATE_SBAS_SYNC" to l.STATE_SBAS_SYNC,
            "STATE_TOW_KNOWN" to l.STATE_TOW_KNOWN, "STATE_GLO_TOD_KNOWN" to l.STATE_GLO_TOD_KNOWN,
            "STATE_2ND_CODE_LOCK" to l.STATE_2ND_CODE_LOCK,
            "ADR_STATE_VALID" to l.ADR_STATE_VALID, "ADR_STATE_RESET" to l.ADR_STATE_RESET,
            "ADR_STATE_CYCLE_SLIP" to l.ADR_STATE_CYCLE_SLIP, "ADR_STATE_HALF_CYCLE_RESOLVED" to l.ADR_STATE_HALF_CYCLE_RESOLVED,
            "ADR_STATE_HALF_CYCLE_REPORTED" to l.ADR_STATE_HALF_CYCLE_REPORTED,
            "MULTIPATH_INDICATOR_UNKNOWN" to l.MULTIPATH_UNKNOWN, "MULTIPATH_INDICATOR_DETECTED" to l.MULTIPATH_DETECTED,
            "MULTIPATH_INDICATOR_NOT_DETECTED" to l.MULTIPATH_NOT_DETECTED,
        )
        for ((name, ours) in pairs) assertEquals(name, p(name), ours)
    }

    @Test fun navigationMessageCodesMatchThePlatform() {
        val l = com.rfwalker.core.gnss.NavMessageLabels
        val n = android.location.GnssNavigationMessage::class.java
        val pairs = listOf(
            "TYPE_UNKNOWN" to l.TYPE_UNKNOWN, "TYPE_GPS_L1CA" to l.TYPE_GPS_L1CA, "TYPE_GPS_L2CNAV" to l.TYPE_GPS_L2CNAV,
            "TYPE_GPS_L5CNAV" to l.TYPE_GPS_L5CNAV, "TYPE_GPS_CNAV2" to l.TYPE_GPS_CNAV2, "TYPE_SBS" to l.TYPE_SBS,
            "TYPE_GLO_L1CA" to l.TYPE_GLO_L1CA, "TYPE_QZS_L1CA" to l.TYPE_QZS_L1CA, "TYPE_BDS_D1" to l.TYPE_BDS_D1,
            "TYPE_BDS_D2" to l.TYPE_BDS_D2, "TYPE_BDS_CNAV1" to l.TYPE_BDS_CNAV1, "TYPE_BDS_CNAV2" to l.TYPE_BDS_CNAV2,
            "TYPE_GAL_I" to l.TYPE_GAL_I, "TYPE_GAL_F" to l.TYPE_GAL_F, "TYPE_IRN_L5CA" to l.TYPE_IRN_L5CA,
            "TYPE_IRN_L5" to l.TYPE_IRN_L5, "TYPE_IRN_L1" to l.TYPE_IRN_L1,
            "STATUS_UNKNOWN" to l.STATUS_UNKNOWN, "STATUS_PARITY_PASSED" to l.STATUS_PARITY_PASSED,
            "STATUS_PARITY_REBUILT" to l.STATUS_PARITY_REBUILT,
        )
        for ((name, ours) in pairs) assertEquals(name, n.getField(name).getInt(null), ours)
    }

    @Test fun telephonyFeatureNamesMatchThePlatform() {
        val platform = listOf(
            PackageManager.FEATURE_TELEPHONY,
            PackageManager.FEATURE_TELEPHONY_RADIO_ACCESS,
            PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION,
            PackageManager.FEATURE_TELEPHONY_CALLING,
            PackageManager.FEATURE_TELEPHONY_DATA,
            PackageManager.FEATURE_TELEPHONY_MESSAGING,
            PackageManager.FEATURE_TELEPHONY_IMS,
            PackageManager.FEATURE_TELEPHONY_GSM,
            PackageManager.FEATURE_TELEPHONY_CDMA,
            PackageManager.FEATURE_TELEPHONY_EUICC,
            PackageManager.FEATURE_TELEPHONY_EUICC_MEP,
            PackageManager.FEATURE_TELEPHONY_MBMS,
        )
        assertEquals(platform, CellularInfoLabels.featureNames)
    }
}
