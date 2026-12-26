package com.rfwalker.core.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Codes are `ScanResult.WIFI_STANDARD_*` as in android.jar (API 36): 7 = 11ad, 8 = 11be. */
class WifiStandardTest {
    @Test fun labelsMatchTheSdkConstants() {
        assertEquals("Wi-Fi 4 (n)", wifiStandardLabel(4))
        assertEquals("Wi-Fi 5 (ac)", wifiStandardLabel(5))
        assertEquals("Wi-Fi 6 (ax)", wifiStandardLabel(6))
        assertEquals("WiGig (ad)", wifiStandardLabel(7))
        assertEquals("Wi-Fi 7 (be)", wifiStandardLabel(8))
    }

    @Test fun wifi7RateUsesCode8() {
        assertEquals(2882.4, PhyRate.maxMbps(standardCode = 8, widthMhz = 160, streams = 2)!!, 0.5)
        assertNull(PhyRate.maxMbps(standardCode = 7, widthMhz = 160, streams = 2)) // 60 GHz WiGig: no table
    }
}
