package com.rfwalker.app.radio.cellular

import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.DataEvent
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Plmn
import com.rfwalker.core.model.ServiceInfo

/** One entry of `SubscriptionManager.getActiveSubscriptionInfoList()`, reduced to what we use. */
data class SimInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val carrier: String?,
    val plmn: Plmn?,
    val isEmbedded: Boolean,
)

/** Events one SIM's `TelephonyCallback` delivers. Called from any thread. */
interface SimListener {
    fun onCellInfo(cells: List<CellObservation>)

    /**
     * [legs] are all legs of `SignalStrength.getCellSignalStrengths()` (LTE, NR, ...), [timestampMillis] is
     * `SignalStrength.getTimestampMillis()` (elapsed realtime) when given.
     */
    fun onSignalStrength(legs: List<CellSignalLeg>, timestampMillis: Long?, raw: String?)
    /** `TelephonyDisplayInfo`: the override and [networkType] (`getNetworkType`, a NETWORK_TYPE_* code). */
    fun onDisplayOverride(override: DisplayOverride, networkType: Int? = null)
    fun onService(service: ServiceInfo)

    /** Data connection, data activity, call state, active data SIM, mobile data switch, and getter snapshots. */
    fun onData(event: DataEvent) {}
}

/**
 * The Android telephony APIs behind an interface that only uses plain types, so the source logic
 * can be tested with a fake. The real one is [AndroidTelephonyGateway].
 */
interface TelephonyGateway {
    /** Runtime permissions the cellular source needs and the app does not have. */
    fun missingPermissions(): List<String>
    fun isAirplaneMode(): Boolean
    fun isLocationEnabled(): Boolean

    /** All active subscriptions, including embedded ones; the source filters. */
    fun activeSims(): List<SimInfo>
    fun defaultDataSubscriptionId(): Int

    /** Calls [onChange] whenever the subscription list changes. Close the handle to stop. */
    fun observeSubscriptions(onChange: () -> Unit): AutoCloseable

    /** Registers the callbacks for one SIM. Throws if the platform refuses (for example a missing permission). */
    fun listen(subscriptionId: Int, listener: SimListener): AutoCloseable

    /**
     * `requestCellInfoUpdate` for one SIM. [onResult] gets the cells, or null if the platform reported an error.
     * The platform may return cached data; compare `measuredElapsedNs`.
     */
    fun requestCellInfoUpdate(subscriptionId: Int, onResult: (List<CellObservation>?) -> Unit)
}
