package com.rfwalker.core.model

import com.rfwalker.core.source.Reading
import com.rfwalker.core.units.Db
import com.rfwalker.core.units.Dbm

/** Raw cell identity as the platform reports it. `UNAVAILABLE` values are already mapped to null. */
data class CellIdentity(
    val rat: Rat,
    val mcc: String?,
    val mnc: String?,
    /** LAC (GSM, WCDMA) or TAC (LTE, NR). */
    val areaCode: Int?,
    /** CID (GSM, WCDMA), CI (LTE), NCI (NR). */
    val cellId: Long?,
    /** PCI (LTE, NR) or PSC (WCDMA). Null for GSM. */
    val pci: Int?,
    /** ARFCN (GSM), UARFCN (WCDMA), EARFCN (LTE), NR-ARFCN (NR). */
    val channel: Int?,
    /** Bands the API reports, when it does (LTE and NR). */
    val bands: List<Int> = emptyList(),
    val bandwidthKhz: Int? = null,
    val bsic: Int? = null,
    /** `CellIdentity.getOperatorAlphaLong` / `Short`, as broadcast by this cell. */
    val operatorLong: String? = null,
    val operatorShort: String? = null,
    /** `getAdditionalPlmns` (API 30): extra PLMNs this cell broadcasts, as "MCCMNC" strings. */
    val additionalPlmns: List<String> = emptyList(),
    /** `getClosedSubscriberGroupInfo` (API 30, LTE and WCDMA): femtocell / closed group info. */
    val csg: CsgInfo? = null,
) {
    val plmn: Plmn? get() = if (mcc != null && mnc != null) Plmn(mcc, mnc) else null
}

data class Plmn(val mcc: String, val mnc: String)

/** `ClosedSubscriberGroupInfo`: indicator, home NodeB name and CSG identity (null when unavailable). */
data class CsgInfo(val indicator: Boolean, val homeNodeBName: String?, val csgId: Int?)

/** Raw signal values. Which fields are filled depends on the RAT; all are optional. */
data class CellSignal(
    /** LTE RSRP, or NR SS-RSRP. */
    val rsrpDbm: Dbm? = null,
    /** LTE RSRQ, or NR SS-RSRQ. */
    val rsrqDb: Db? = null,
    /** LTE RSSNR, or NR SS-SINR. */
    val sinrDb: Db? = null,
    /** GSM RSSI, or LTE RSSI. */
    val rssiDbm: Dbm? = null,
    /** WCDMA RSCP. */
    val rscpDbm: Dbm? = null,
    val ecNoDb: Db? = null,
    val csiRsrpDbm: Dbm? = null,
    val csiRsrqDb: Db? = null,
    val csiSinrDb: Db? = null,
    val cqi: Int? = null,
    val timingAdvance: Int? = null,
    val ber: Int? = null,
    /** `getLevel`: 0..4 bars as the phone itself grades this signal. */
    val level: Int? = null,
    /** `getAsuLevel`, raw ASU (range depends on the RAT). */
    val asu: Int? = null,
    /** LTE `getCqiTableIndex` (API 31), 1..6. */
    val cqiTableIndex: Int? = null,
    /** NR `getCsiCqiReport` (API 31), CQI values 0..15. */
    val csiCqiReport: List<Int> = emptyList(),
    /** NR `getCsiCqiTableIndex` (API 31), 1..3. */
    val csiCqiTableIndex: Int? = null,
    /** NR `getTimingAdvanceMicros` (API 34), 0..1282 µs. */
    val timingAdvanceMicros: Int? = null,
)

/** One leg of `SignalStrength.getCellSignalStrengths()` (for example LTE and NR in 5G NSA). */
data class CellSignalLeg(val rat: Rat, val signal: CellSignal)

/** One cell from `CellInfo`, with the platform's own `toString()` kept for the raw dump. */
data class CellObservation(
    val identity: CellIdentity,
    val signal: CellSignal,
    val isRegistered: Boolean,
    /** `CellInfo.getTimestampMillis()` converted to elapsed-realtime ns, when the platform gives it. */
    val measuredElapsedNs: Long?,
    val rawDump: String,
    /** `CellInfo.getCellConnectionStatus`: 0 none, 1 primary serving, 2 secondary serving; null when unknown. */
    val connectionStatus: Int? = null,
)

/**
 * `ServiceState` for one SIM. Codes are kept as the platform gives them; `RegistrationLabels` turns them into text.
 * Fields after [operatorName] were added in build 10; null / empty means not given or refused.
 */
data class ServiceInfo(
    val inService: Boolean,
    val roaming: Boolean,
    val operatorName: String?,
    /** `getState()`: 0 in service, 1 out of service, 2 emergency only, 3 radio off. */
    val state: Int? = null,
    val operatorShort: String? = null,
    /** `getOperatorNumeric()`, "MCCMNC" of the registered network. */
    val operatorNumeric: String? = null,
    val isManualSelection: Boolean? = null,
    val isSearching: Boolean? = null,
    /** `getChannelNumber()` of the primary serving cell. */
    val channelNumber: Int? = null,
    /** `getDuplexMode()`: 0 unknown, 1 FDD, 2 TDD. */
    val duplexMode: Int? = null,
    /** `getCellBandwidths()` in kHz, primary first; 2+ entries mean carrier aggregation. */
    val cellBandwidthsKhz: List<Int> = emptyList(),
    /** `isUsingNonTerrestrialNetwork()` (API 35): satellite. */
    val nonTerrestrial: Boolean? = null,
    val registrations: List<RegistrationEntry> = emptyList(),
    val rawDump: String? = null,
) {
    /** The CS (voice) registration: cellular first, then Wi-Fi. */
    val voiceRegistration: RegistrationEntry? get() = pick(RegistrationEntry.DOMAIN_CS)

    /** The PS (data) registration: cellular first, then Wi-Fi. */
    val dataRegistration: RegistrationEntry? get() = pick(RegistrationEntry.DOMAIN_PS)

    private fun pick(bit: Int): RegistrationEntry? {
        val matching = registrations.filter { (it.domain ?: 0) and bit != 0 }
        return matching.firstOrNull { it.transport == RegistrationEntry.TRANSPORT_WWAN } ?: matching.firstOrNull()
    }
}

/** One `NetworkRegistrationInfo` (API 30). Codes raw; null when not given or the API level is too low. */
data class RegistrationEntry(
    /** 1 CS, 2 PS, 3 CS + PS (bit field). */
    val domain: Int? = null,
    /** 1 WWAN (cellular), 2 WLAN (Wi-Fi calling). */
    val transport: Int? = null,
    /** A `TelephonyManager.NETWORK_TYPE_*` code. */
    val accessNetworkTech: Int? = null,
    /** `NetworkRegistrationInfo.SERVICE_TYPE_*` codes. */
    val availableServices: List<Int> = emptyList(),
    val registeredPlmn: String? = null,
    /** `isRegistered` / `isRoaming` / `isSearching`: may be adjusted by carrier config (deprecated in API 34). */
    val isRegistered: Boolean? = null,
    val isRoaming: Boolean? = null,
    val isSearching: Boolean? = null,
    /** `isNetworkRegistered` / `isNetworkRoaming` / `isNetworkSearching` (API 34): the network's own view. */
    val networkRegistered: Boolean? = null,
    val networkRoaming: Boolean? = null,
    val networkSearching: Boolean? = null,
    /** `getRejectCause()` (API 35): 3GPP reject cause number; 0 when none. */
    val rejectCause: Int? = null,
    /** `isNonTerrestrialNetwork()` (API 35). */
    val nonTerrestrial: Boolean? = null,
    val rawDump: String,
) {
    companion object {
        const val DOMAIN_CS = 1
        const val DOMAIN_PS = 2
        const val TRANSPORT_WWAN = 1
        const val TRANSPORT_WLAN = 2
    }
}

/** `TelephonyDisplayInfo.getOverrideNetworkType()`. */
enum class DisplayOverride { NONE, LTE_CA, LTE_ADVANCED_PRO, NR_NSA, NR_ADVANCED }

/**
 * Everything the app knows about one physical SIM at one moment. Cells are already assigned to this SIM
 * (see `SimAssignment`). Band, frequency, mode label and quality are derived from this, never stored in it.
 */
data class SimCellReading(
    val subscriptionId: Int,
    val slotIndex: Int,
    val carrier: String?,
    val simPlmn: Plmn?,
    val isDataSim: Boolean,
    val service: ServiceInfo?,
    val displayOverride: DisplayOverride,
    val cells: List<CellObservation>,
    /** Every leg of `SignalStrength.getCellSignalStrengths()`, in platform order. */
    val signalLegs: List<CellSignalLeg>,
    val rawSignalStrength: String?,
    /** Everything this SIM's own callbacks delivered, before cells were assigned to SIMs (for the raw dump). */
    val deliveredCells: List<CellObservation> = emptyList(),
    /** `SignalStrength.getTimestampMillis()` (elapsed realtime ms), when given. */
    val signalTimestampMillis: Long? = null,
    /** `TelephonyDisplayInfo.getNetworkType()` (a NETWORK_TYPE_* code), when received. */
    val displayNetworkType: Int? = null,
    /** Data and call state from the data / call listeners (build 11); null until the first one fires. */
    val data: DataInfo? = null,
) : Reading {
    /** The NR leg of `SignalStrength`; the only NR source in many NSA cases. Derived from [signalLegs]. */
    val nrSignalStrength: CellSignal? get() = signalLegs.firstOrNull { it.rat == Rat.NR }?.signal
}
