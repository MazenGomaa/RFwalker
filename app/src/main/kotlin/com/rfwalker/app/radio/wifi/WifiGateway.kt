package com.rfwalker.app.radio.wifi

import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiPhoneCaps

/**
 * The Android Wi-Fi APIs behind an interface that only uses plain types, so the source logic can be tested with a
 * fake. The real one is [AndroidWifiGateway].
 */
interface WifiGateway {
    /** Runtime permissions the Wi-Fi source needs and the app does not have. */
    fun missingPermissions(): List<String>
    fun isLocationEnabled(): Boolean
    fun isWifiEnabled(): Boolean

    /** `WifiManager.startScan()`. False means the platform refused (throttled) and no scan will happen. */
    fun startScan(): Boolean

    /** The platform's current scan result list (possibly cached). Empty when it cannot be read. */
    fun scanResults(): List<WifiApReading>

    /**
     * Calls [onBroadcast] on every scan-results broadcast, including scans other apps or the system started.
     * The argument is `EXTRA_RESULTS_UPDATED`. Close the handle to stop.
     */
    fun observeScanResults(onBroadcast: (resultsUpdated: Boolean) -> Unit): AutoCloseable

    /** Calls [onChange] when the connected Wi-Fi network's capabilities change or the network is lost. */
    fun observeLink(onChange: () -> Unit): AutoCloseable

    /** The connected link as of now, or null when not connected to Wi-Fi. */
    fun currentLink(): WifiLinkReading?

    /** `WifiManager.isScanThrottleEnabled()`; null when it cannot be read. */
    fun scanThrottleEnabled(): Boolean? = null

    /** What this phone's Wi-Fi supports; null when it cannot be read. */
    fun phoneCapabilities(): WifiPhoneCaps? = null
}
