package com.rfwalker.core.model

/**
 * Build 11 cellular values. Codes are kept as the platform gives them (labels live in `CellularInfoLabels`);
 * null means not given, refused, or the API level is too low.
 */

/** Why the phone number is or is not shown. */
enum class PhoneNumberStatus { OK, EMPTY, NO_PERMISSION, ERROR }

/**
 * One SIM's subscription and carrier info: `SubscriptionInfo` plus the per-SIM `TelephonyManager`. Read when the SIM
 * chip opens and again when the subscription list changes (not polled).
 */
data class SimDetails(
    val subscriptionId: Int,
    val slotIndex: Int,
    // SubscriptionInfo
    val carrierId: Int? = null,
    val countryIso: String? = null,
    val cardId: Int? = null,
    /** `getPortIndex` (API 33). */
    val portIndex: Int? = null,
    /** `getDataRoaming`: 0 not allowed, 1 allowed (the user's setting). */
    val dataRoamingSetting: Int? = null,
    /** `getUsageSetting` (API 33): 1 default, 2 voice centric, 3 data centric. */
    val usageSetting: Int? = null,
    val opportunistic: Boolean? = null,
    /** True when `getGroupUuid` is set (the SIM belongs to a subscription group). */
    val inGroup: Boolean? = null,
    /** `getSubscriptionType`: 0 local SIM, 1 remote SIM. */
    val subscriptionType: Int? = null,
    /** `getServiceCapabilities` (API 35): 1 voice, 2 SMS, 3 data. */
    val serviceCapabilities: List<Int> = emptyList(),
    // per-SIM TelephonyManager
    /** `getSimState`: 5 ready, 1 absent, ... */
    val simState: Int? = null,
    val simCarrierId: Int? = null,
    val simCarrierName: String? = null,
    /** `getSimSpecificCarrierId` / `Name`: the MVNO when there is one. */
    val simSpecificCarrierId: Int? = null,
    val simSpecificCarrierName: String? = null,
    /** "MCCMNC" of the SIM. */
    val simOperator: String? = null,
    val simOperatorName: String? = null,
    val simCountryIso: String? = null,
    /** "MCCMNC" of the registered network. */
    val networkOperator: String? = null,
    val networkOperatorName: String? = null,
    val networkCountryIso: String? = null,
    val networkRoaming: Boolean? = null,
    val dataRoamingEnabled: Boolean? = null,
    /** `getNetworkSelectionMode` (API 30): 1 automatic, 2 manual. */
    val networkSelectionMode: Int? = null,
    /** `SubscriptionManager.getPhoneNumber` (API 33); only shown with [PhoneNumberStatus.OK]. */
    val phoneNumber: String? = null,
    val phoneNumberStatus: PhoneNumberStatus = PhoneNumberStatus.EMPTY,
    /** `SubscriptionInfo.toString()` for the raw dump. */
    val rawDump: String? = null,
)

/**
 * Data and call state of one SIM, from the `TelephonyCallback` listeners (no polling). [voiceNetworkTypeNow],
 * [dataNetworkTypeNow] and [dataEnabled] are read with the getters when a service or data callback fires.
 */
data class DataInfo(
    /** `onDataConnectionStateChanged` state: -1 unknown, 0 disconnected, 1 connecting, 2 connected, 3 suspended, 4 disconnecting, 5 handover. */
    val dataState: Int? = null,
    /** The NETWORK_TYPE_* code given with the data state. */
    val dataNetworkType: Int? = null,
    /** `onDataActivity`: 0 none, 1 in, 2 out, 3 in and out, 4 dormant. */
    val dataActivity: Int? = null,
    /** `onCallStateChanged`: 0 idle, 1 ringing, 2 off hook. */
    val callState: Int? = null,
    /** `onActiveDataSubscriptionIdChanged`: the SIM that carries data now (may differ from the default for a while). */
    val activeDataSubId: Int? = null,
    /** `onUserMobileDataStateChanged`: the user's mobile data switch. */
    val userMobileDataEnabled: Boolean? = null,
    val voiceNetworkTypeNow: Int? = null,
    val dataNetworkTypeNow: Int? = null,
    val dataEnabled: Boolean? = null,
)

/** One callback or getter result that changes [DataInfo]. */
sealed interface DataEvent {
    data class Connection(val state: Int, val networkType: Int) : DataEvent
    data class Activity(val direction: Int) : DataEvent
    data class Call(val state: Int) : DataEvent
    data class ActiveDataSub(val subscriptionId: Int) : DataEvent
    data class UserMobileData(val enabled: Boolean) : DataEvent
    /** Getter values; a null (refused or failed) keeps the earlier value. */
    data class Snapshot(val voiceNetworkType: Int?, val dataNetworkType: Int?, val dataEnabled: Boolean?) : DataEvent
}

fun DataInfo.withEvent(e: DataEvent): DataInfo = when (e) {
    is DataEvent.Connection -> copy(dataState = e.state, dataNetworkType = e.networkType)
    is DataEvent.Activity -> copy(dataActivity = e.direction)
    is DataEvent.Call -> copy(callState = e.state)
    is DataEvent.ActiveDataSub -> copy(activeDataSubId = e.subscriptionId)
    is DataEvent.UserMobileData -> copy(userMobileDataEnabled = e.enabled)
    is DataEvent.Snapshot -> copy(
        voiceNetworkTypeNow = e.voiceNetworkType ?: voiceNetworkTypeNow,
        dataNetworkTypeNow = e.dataNetworkType ?: dataNetworkTypeNow,
        dataEnabled = e.dataEnabled ?: dataEnabled,
    )
}

/**
 * A cellular data network as `ConnectivityManager` reports it (listen only). [subscriptionId] comes from the
 * network's `TelephonyNetworkSpecifier`. [net] reuses the Wi-Fi IP-layer type; the Wi-Fi-only fields stay null.
 */
data class MobileNetwork(
    val subscriptionId: Int?,
    val net: WifiNetInfo,
    val notRoaming: Boolean? = null,
    val notCongested: Boolean? = null,
    val notSuspended: Boolean? = null,
    /** `NET_CAPABILITY_TEMPORARILY_NOT_METERED` (API 30). */
    val temporarilyNotMetered: Boolean? = null,
)

/** One carrier config key and its raw value as text (`ConfigValues.format`); null when the key is absent. */
data class CarrierConfigEntry(val key: String, val value: String?)

/** `TelephonyManager.getEmergencyNumberList` entry. Categories and sources are the platform's code lists. */
data class EmergencyNumberInfo(
    val number: String,
    val countryIso: String,
    val mnc: String,
    val categories: List<Int>,
    val sources: List<Int>,
    /** 0 unknown, 1 emergency, 2 normal. */
    val routing: Int?,
    val urns: List<String>,
)

/** What this phone's telephony supports. [features] maps PackageManager feature names to "has it". */
data class CellularPhoneCaps(
    val activeModemCount: Int? = null,
    val supportedModemCount: Int? = null,
    /** 0 none, 1 GSM, 2 CDMA, 3 SIP. */
    val phoneType: Int? = null,
    val voiceCapable: Boolean? = null,
    val smsCapable: Boolean? = null,
    val dataCapable: Boolean? = null,
    val concurrentVoiceData: Boolean? = null,
    /** `isMultiSimSupported`: 0 allowed, 1 not supported by hardware, 2 not supported by carrier. */
    val multiSimSupport: Int? = null,
    val worldPhone: Boolean? = null,
    val rttSupported: Boolean? = null,
    val hearingAidSupported: Boolean? = null,
    /** `isRadioInterfaceCapabilitySupported(CAPABILITY_SLICING_CONFIG_SUPPORTED)` (API 31). */
    val slicingConfigSupported: Boolean? = null,
    /** `getTypeAllocationCode(slot)` per slot; null where refused. */
    val typeAllocationCodes: List<String?> = emptyList(),
    val maxActiveSubscriptions: Int? = null,
    val defaultVoiceSubId: Int? = null,
    val defaultSmsSubId: Int? = null,
    val defaultDataSubId: Int? = null,
    val activeDataSubId: Int? = null,
    val features: Map<String, Boolean?> = emptyMap(),
)
