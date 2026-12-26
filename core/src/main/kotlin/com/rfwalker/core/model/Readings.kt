package com.rfwalker.core.model

import com.rfwalker.core.source.Reading
import com.rfwalker.core.units.Db
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz

/** Raw values only. Band, frequency class and quality are derived elsewhere, never stored here. */
enum class Rat { GSM, UMTS, LTE, NR }

/** Everything the Wi-Fi source emits: scan results ([WifiApReading]) or the connected link. */
sealed interface WifiReading : Reading

/**
 * One access point from one scan result, raw platform values.
 * [channelWidthCode] is the Android `ScanResult.CHANNEL_WIDTH_*` constant (0=20, 1=40, 2=80, 3=160, 4=80+80, 5=320).
 * [standardCode] is `ScanResult.WIFI_STANDARD_*` (0 unknown, 1 legacy, 4 n, 5 ac, 6 ax, 7 ad, 8 be).
 * [centerFreq0Mhz]/[centerFreq1Mhz] are 0 when the platform gave none.
 * [scanTimestampUs] is `ScanResult.timestamp` (microseconds since boot).
 */
data class WifiApReading(
    val ssid: String?,
    val bssid: String,
    val rssiDbm: Dbm,
    val freqMhz: Mhz,
    val channelWidthCode: Int = 0,
    val centerFreq0Mhz: Int = 0,
    val centerFreq1Mhz: Int = 0,
    val standardCode: Int = 0,
    val capabilities: String = "",
    val scanTimestampUs: Long? = null,
    val is80211mcResponder: Boolean = false,
    /** `ScanResult.is80211azNtbResponder()` (API 35); false below API 35. */
    val is80211azResponder: Boolean = false,
    /** BSS Load element (IE 11) as the AP sent it: associated station count; null when the AP sends no BSS Load. */
    val bssLoadStationCount: Int? = null,
    /** BSS Load channel utilisation, raw 0–255 (255 = 100 % busy); null when the AP sends no BSS Load. */
    val bssLoadUtilizationRaw: Int? = null,
    /** Every information element of the beacon/probe response, raw. Parsed values come from `BeaconIes.parse`. */
    val ies: List<RawIe> = emptyList(),
    /** `ScanResult.getSecurityTypes()` codes (API 33+), null below API 33. */
    val securityTypes: List<Int>? = null,
    /** Wi-Fi 7 multi-link (API 34+): AP MLD MAC, this link's id, number of affiliated links. Null when absent. */
    val apMldMac: String? = null,
    val apMloLinkId: Int? = null,
    val affiliatedMloLinks: Int? = null,
    val passpoint: Boolean = false,
    val operatorFriendlyName: String? = null,
    val venueName: String? = null,
) : WifiReading

/**
 * One information element from a beacon or probe response, as `ScanResult.getInformationElements()` gives it:
 * [id], [idExt] (only meaningful when id is 255), and the body bytes without the id/length/ext header.
 */
class RawIe(val id: Int, val idExt: Int, val bytes: ByteArray) {
    override fun equals(other: Any?) = other is RawIe && id == other.id && idExt == other.idExt && bytes.contentEquals(other.bytes)
    override fun hashCode() = (id * 31 + idExt) * 31 + bytes.contentHashCode()
    override fun toString() = "RawIe(id=$id, ext=$idExt, len=${bytes.size})"
}

/** The connected Wi-Fi link (not scan-throttled). Speeds are Mbps; null when the platform has none. */
data class WifiLinkReading(
    val ssid: String?,
    val bssid: String?,
    val rssiDbm: Dbm,
    val freqMhz: Mhz?,
    val standardCode: Int = 0,
    val linkSpeedMbps: Int? = null,
    val txLinkSpeedMbps: Int? = null,
    val rxLinkSpeedMbps: Int? = null,
    val maxTxSpeedMbps: Int? = null,
    val maxRxSpeedMbps: Int? = null,
    /** `WifiInfo.getCurrentSecurityType()` (API 31), a `securityTypeLabel` code; null when unknown. */
    val currentSecurityType: Int? = null,
    val hiddenSsid: Boolean = false,
    val passpointFqdn: String? = null,
    val passpointProvider: String? = null,
    /** Wi-Fi 7 multi-link (API 33): AP MLD MAC, this link's id, number of associated links. */
    val apMldMac: String? = null,
    val apMloLinkId: Int? = null,
    val associatedMloLinks: Int? = null,
    val net: WifiNetInfo? = null,
    val counters: IfaceCounters? = null,
) : WifiReading

/**
 * The connected network as Android's ConnectivityManager reports it (LinkProperties and NetworkCapabilities).
 * Addresses are kept as text with their prefix length ("192.168.1.20/24"). [estDownKbps]/[estUpKbps] are Android's
 * own estimate, not a measurement.
 */
data class WifiNetInfo(
    val interfaceName: String? = null,
    val ipv4: List<String> = emptyList(),
    val ipv6: List<String> = emptyList(),
    val gateways: List<String> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val privateDnsActive: Boolean? = null,
    val privateDnsServer: String? = null,
    val domains: String? = null,
    val mtu: Int? = null,
    val dhcpServer: String? = null,
    val nat64Prefix: String? = null,
    val validated: Boolean? = null,
    val captivePortal: Boolean? = null,
    val notMetered: Boolean? = null,
    val estDownKbps: Int? = null,
    val estUpKbps: Int? = null,
    val signalStrength: Int? = null,
)

/**
 * What this phone's Wi-Fi supports, as `WifiManager` / `PackageManager` report it. Null = the API is missing on
 * this Android version or the call failed. [usableChannelsMhz] are the frequencies Android allows here for a client
 * (`getUsableChannels`, API 31), per band label.
 */
data class WifiPhoneCaps(
    val bands: Map<String, Boolean?> = emptyMap(),
    val standards: Map<String, Boolean?> = emptyMap(),
    val security: Map<String, Boolean?> = emptyMap(),
    val features: Map<String, Boolean?> = emptyMap(),
    val maxSignalLevel: Int? = null,
    val scanThrottleEnabled: Boolean? = null,
    val usableChannelsMhz: Map<String, List<Int>>? = null,
)

/** Raw cumulative byte counters of one network interface (`TrafficStats`, API 31); null when unsupported. */
data class IfaceCounters(val interfaceName: String, val rxBytes: Long?, val txBytes: Long?)

/**
 * One Wi-Fi RTT ranging result for one AP, raw from `RangingResult`. [status] is the platform code
 * (`STATUS_SUCCESS` 0, `STATUS_FAIL` 1, `STATUS_RESPONDER_DOES_NOT_SUPPORT_IEEE80211MC` 2). The measured values are
 * null unless the status is success (the platform throws for them otherwise). [distanceMm] can be negative near the
 * AP; it is kept as reported. [elapsedNs] is elapsed realtime when the result arrived, [wallClockMs] the wall clock.
 */
data class RttResult(
    val bssid: String,
    val status: Int,
    val distanceMm: Int?,
    val distanceStdDevMm: Int?,
    val rssiDbm: Int?,
    val attempted: Int?,
    val successful: Int?,
    val elapsedNs: Long,
    val wallClockMs: Long,
    /** `is80211azNtbMeasurement()` (API 35); null below API 35 or on failure. */
    val is80211az: Boolean? = null,
    /** `getRangingTimestampMillis()` (API 28), the platform's own timestamp; null when absent. */
    val rangingTimestampMs: Long? = null,
    /** `is80211mcMeasurement()` (API 31); null on failure. Not inferred from [is80211az]. */
    val is80211mc: Boolean? = null,
    /** `getMeasurementChannelFrequencyMHz()` (API 34); null when unspecified. */
    val freqMhz: Int? = null,
    /** `getMeasurementBandwidth()` (API 34), a `ScanResult.CHANNEL_WIDTH_*` code; null when unspecified. */
    val bandwidthCode: Int? = null,
    /** `getLci()` (API 35): the location the AP claims, raw bytes as hex; null when the AP sent none. */
    val lciHex: String? = null,
    /** `getLcr()` (API 35): the street address the AP claims, raw bytes as hex; null when the AP sent none. */
    val lcrHex: String? = null,
) {
    companion object {
        const val STATUS_SUCCESS = 0
        const val STATUS_FAIL = 1
        const val STATUS_NO_80211MC = 2
    }
}

/**
 * One Wi-Fi Direct peer, raw from `WifiP2pDevice`. [primaryType]/[secondaryType] are the platform strings
 * ("10-0050F204-5"), decoded for display by `P2pLabels`. [status] is the platform code (0 connected … 4 unavailable).
 * [vendorIes] (API 33) and [ipAddress] (API 35) are empty/null below those levels.
 */
data class P2pPeer(
    val mac: String,
    val name: String?,
    val primaryType: String?,
    val secondaryType: String?,
    val status: Int,
    val isGroupOwner: Boolean,
    val wpsPbc: Boolean,
    val wpsKeypad: Boolean,
    val wpsDisplay: Boolean,
    val serviceDiscovery: Boolean,
    val wfd: P2pWfd? = null,
    val vendorIes: List<RawIe> = emptyList(),
    val ipAddress: String? = null,
)

/**
 * Wi-Fi Display (Miracast) info of a peer, raw from `WifiP2pWfdInfo`. [deviceType] is the platform code
 * (0 source, 1 primary sink, 2 secondary sink, 3 source or primary sink). [maxThroughputMbps] as the peer reports it.
 * [deviceInfoRaw] and [r2Supported] are API 31.
 */
data class P2pWfd(
    val enabled: Boolean,
    val deviceType: Int,
    val sessionAvailable: Boolean,
    val contentProtection: Boolean,
    val controlPort: Int,
    val maxThroughputMbps: Int,
    val deviceInfoRaw: Int? = null,
    val r2Supported: Boolean? = null,
)

/** Emitted once when the phone stops being connected to a Wi-Fi network. */
data object WifiLinkLost : WifiReading
