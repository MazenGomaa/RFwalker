package com.rfwalker.app.radio.cellular

import com.rfwalker.core.model.CarrierConfigEntry
import com.rfwalker.core.model.CellularPhoneCaps
import com.rfwalker.core.model.EmergencyNumberInfo
import com.rfwalker.core.model.IfaceCounters
import com.rfwalker.core.model.MobileNetwork
import com.rfwalker.core.model.SimDetails

/**
 * Cellular values read on demand (build 11): when the SIM chip or the Phone sub-view opens, and again on the
 * platform's change callbacks. Never polled. Every getter is wrapped so one refusal gives "—", never a crash.
 */
interface CellularInfoGateway {
    /** SubscriptionInfo + per-SIM TelephonyManager values; null when the subscription is gone. */
    fun simDetails(subscriptionId: Int): SimDetails?

    /** The chosen carrier config keys; null when the platform refused or has no config for this SIM. */
    fun carrierConfig(subscriptionId: Int): List<CarrierConfigEntry>?

    /** `getEmergencyNumberList`, per subscription id; null when refused. */
    fun emergencyNumbers(): Map<Int, List<EmergencyNumberInfo>>?

    fun phoneCaps(): CellularPhoneCaps

    /** Calls [onChange] when the subscription list or a carrier config changes. Close the handle to stop. */
    fun observeChanges(onChange: () -> Unit): AutoCloseable
}

/**
 * Cellular data networks from `ConnectivityManager` (listen only, never a request) and the interface byte counters.
 */
interface MobileNetworkGateway {
    /** [onChange] gets the full list of cellular internet networks whenever one appears, changes or goes away. */
    fun observe(onChange: (List<MobileNetwork>) -> Unit): AutoCloseable

    /** `TrafficStats.getRx/TxBytes(iface)` (API 31); null when unsupported. */
    fun counters(interfaceName: String): IfaceCounters?

    /** `TrafficStats.getMobileRx/TxBytes`: all mobile interfaces together. Interface name "mobile (all)". */
    fun totalMobile(): IfaceCounters?
}
