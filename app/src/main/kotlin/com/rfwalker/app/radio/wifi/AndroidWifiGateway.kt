package com.rfwalker.app.radio.wifi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.TrafficStats
import com.rfwalker.core.model.IfaceCounters
import com.rfwalker.core.model.WifiNetInfo
import java.net.Inet4Address
import java.net.Inet6Address
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult
import com.rfwalker.core.model.WifiPhoneCaps
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.core.content.ContextCompat
import com.rfwalker.app.permissions.Feature
import com.rfwalker.core.model.RawIe
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.wifi.BssLoadParser
import com.rfwalker.core.units.Mhz
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Public SDK only. Maps platform classes to the plain types in `:core`; unknown (-1 / redacted) becomes null. */
@Singleton
class AndroidWifiGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : WifiGateway {
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    @Volatile private var linkCaps: NetworkCapabilities? = null
    @Volatile private var linkProps: LinkProperties? = null
    @Volatile private var linkNetwork: Network? = null

    // During make-before-break or a roam to a new Network the new network's callbacks can come before onLost(old):
    // the cached values belong to [linkNetwork] and only its own onLost clears them.
    @Synchronized private fun capsChanged(network: Network, caps: NetworkCapabilities) {
        if (network != linkNetwork) {
            linkNetwork = network
            linkProps = runCatching { connectivity.getLinkProperties(network) }.getOrNull()
        }
        linkCaps = caps
    }

    @Synchronized private fun propsChanged(network: Network, lp: LinkProperties) {
        if (network == linkNetwork || linkNetwork == null) { linkNetwork = network; linkProps = lp }
    }

    @Synchronized private fun lost(network: Network) {
        if (network == linkNetwork) { linkNetwork = null; linkCaps = null; linkProps = null }
    }

    override fun missingPermissions(): List<String> =
        Feature.WIFI.permissions().filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }

    override fun isLocationEnabled(): Boolean =
        context.getSystemService(LocationManager::class.java)?.isLocationEnabled ?: false

    override fun isWifiEnabled(): Boolean = wifi?.isWifiEnabled ?: false

    @Suppress("DEPRECATION") // still the only way to request a scan (04-wifi.md)
    override fun startScan(): Boolean = wifi?.startScan() ?: false

    @Suppress("MissingPermission")
    override fun scanResults(): List<WifiApReading> = wifi?.scanResults.orEmpty().map { it.toReading() }

    override fun observeScanResults(onBroadcast: (resultsUpdated: Boolean) -> Unit): AutoCloseable {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                onBroadcast(intent?.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false) ?: false)
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return AutoCloseable { runCatching { context.unregisterReceiver(receiver) } }
    }

    override fun observeLink(onChange: () -> Unit): AutoCloseable {
        // FLAG_INCLUDE_LOCATION_INFO (API 31) is what makes the platform fill in SSID and BSSID.
        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { capsChanged(network, caps); onChange() }
                override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { propsChanged(network, lp); onChange() }
                override fun onLost(network: Network) { lost(network); onChange() }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { capsChanged(network, caps); onChange() }
                override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { propsChanged(network, lp); onChange() }
                override fun onLost(network: Network) { lost(network); onChange() }
            }
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        connectivity.registerNetworkCallback(request, callback)
        return AutoCloseable {
            linkCaps = null
            linkProps = null
            linkNetwork = null
            runCatching { connectivity.unregisterNetworkCallback(callback) }
        }
    }

    override fun currentLink(): WifiLinkReading? {
        val caps = linkCaps ?: return null
        val info = caps.transportInfo as? WifiInfo ?: return null
        if (info.rssi <= INVALID_RSSI) return null
        val net = runCatching { netInfoOf(caps, linkProps) }.getOrNull()
        val iface = net?.interfaceName
        val counters = if (iface != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching {
            IfaceCounters(
                iface,
                TrafficStats.getRxBytes(iface).takeIf { it != TrafficStats.UNSUPPORTED.toLong() },
                TrafficStats.getTxBytes(iface).takeIf { it != TrafficStats.UNSUPPORTED.toLong() },
            )
        }.getOrNull() else null
        val secType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.currentSecurityType.takeIf { it >= 0 } else null
        // associatedMloLinks is API 34 (apMldMacAddress / apMloLinkId are 33): gate on the highest call in the block.
        val mlo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) runCatching {
            Triple(info.apMldMacAddress?.toString(), info.apMloLinkId.takeIf { it >= 0 }, info.associatedMloLinks.size.takeIf { it > 0 })
        }.getOrNull() else null
        return WifiLinkReading(
            ssid = cleanSsid(info.ssid),
            bssid = info.bssid?.takeIf { it != REDACTED_BSSID },
            rssiDbm = Dbm(info.rssi),
            freqMhz = info.frequency.takeIf { it > 0 }?.let { Mhz(it.toDouble()) },
            standardCode = info.wifiStandard,
            linkSpeedMbps = info.linkSpeed.takeIf { it > 0 },
            txLinkSpeedMbps = info.txLinkSpeedMbps.takeIf { it > 0 },
            rxLinkSpeedMbps = info.rxLinkSpeedMbps.takeIf { it > 0 },
            maxTxSpeedMbps = info.maxSupportedTxLinkSpeedMbps.takeIf { it > 0 },
            maxRxSpeedMbps = info.maxSupportedRxLinkSpeedMbps.takeIf { it > 0 },
            currentSecurityType = secType,
            hiddenSsid = info.hiddenSSID,
            passpointFqdn = info.passpointFqdn,
            passpointProvider = info.passpointProviderFriendlyName,
            apMldMac = mlo?.first,
            apMloLinkId = mlo?.second,
            associatedMloLinks = mlo?.third,
            net = net,
            counters = counters,
        )
    }

    override fun scanThrottleEnabled(): Boolean? = runCatching { wifi?.isScanThrottleEnabled }.getOrNull()

    /** [f] runs only from API [minSdk]; Lint reads the annotation (docs/02-architecture.md "API level rule"). */
    @ChecksSdkIntAtLeast(parameter = 0, lambda = 1)
    private inline fun q(minSdk: Int, f: () -> Boolean): Boolean? =
        if (Build.VERSION.SDK_INT >= minSdk) runCatching(f).getOrNull() else null

    override fun phoneCapabilities(): WifiPhoneCaps? {
        val w = wifi ?: return null
        val pm = context.packageManager
        return WifiPhoneCaps(
            bands = linkedMapOf(
                "2.4 GHz" to q(Build.VERSION_CODES.S) { w.is24GHzBandSupported }, "5 GHz" to q(0) { w.is5GHzBandSupported },
                "6 GHz" to q(0) { w.is6GHzBandSupported }, "60 GHz" to q(Build.VERSION_CODES.S) { w.is60GHzBandSupported },
            ),
            standards = linkedMapOf(
                "Wi-Fi 4 (n)" to q(0) { w.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11N) },
                "Wi-Fi 5 (ac)" to q(0) { w.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11AC) },
                "Wi-Fi 6 (ax)" to q(0) { w.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11AX) },
                "Wi-Fi 7 (be)" to q(Build.VERSION_CODES.TIRAMISU) { w.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11BE) },
            ),
            security = linkedMapOf(
                "WPA3-Personal (SAE)" to q(0) { w.isWpa3SaeSupported },
                "WPA3 SAE hash-to-element" to q(Build.VERSION_CODES.S) { w.isWpa3SaeH2eSupported },
                "WPA3 SAE public key" to q(Build.VERSION_CODES.S) { w.isWpa3SaePublicKeySupported },
                "WPA3-Enterprise 192-bit" to q(0) { w.isWpa3SuiteBSupported },
                "Enhanced Open (OWE)" to q(0) { w.isEnhancedOpenSupported },
                "Easy Connect (DPP)" to q(0) { w.isEasyConnectSupported },
            ),
            features = linkedMapOf(
                "Wi-Fi Direct (P2P)" to q(0) { w.isP2pSupported },
                "RTT to access points" to q(0) { w.isDeviceToApRttSupported },
                "RTT (system feature)" to q(0) { pm.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT) },
                "Wi-Fi Aware (NAN)" to q(0) { pm.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE) },
                "Passpoint" to q(0) { pm.hasSystemFeature(PackageManager.FEATURE_WIFI_PASSPOINT) },
                "TDLS" to q(0) { w.isTdlsSupported },
                "Client + hotspot at once" to q(0) { w.isStaApConcurrencySupported },
                "Two client links (local only)" to q(Build.VERSION_CODES.S) { w.isStaConcurrencyForLocalOnlyConnectionsSupported },
                "Two client links (internet)" to q(Build.VERSION_CODES.TIRAMISU) { w.isStaConcurrencyForMultiInternetSupported },
                "Make-before-break switching" to q(Build.VERSION_CODES.S) { w.isMakeBeforeBreakWifiSwitchingSupported },
                "Bridged hotspot (two bands)" to q(Build.VERSION_CODES.S) { w.isBridgedApConcurrencySupported },
            ),
            maxSignalLevel = runCatching { w.maxSignalLevel }.getOrNull(),
            scanThrottleEnabled = scanThrottleEnabled(),
            // getUsableChannels needs WifiScanner.WIFI_BAND_* constants, which are system-only: not used
            // (docs/13-open-questions.md, 2026-11-05).
            usableChannelsMhz = null,
        )
    }

    private fun ScanResult.toReading(): WifiApReading {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) wifiSsid?.toString() else @Suppress("DEPRECATION") SSID
        // Every information element, raw (public informationElements, API 30). A bad element must not drop the AP.
        val ies = runCatching {
            informationElements.mapNotNull { e ->
                runCatching {
                    val copy = e.bytes.duplicate()
                    RawIe(e.id, e.idExt, ByteArray(copy.remaining()).also { copy.get(it) })
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
        val load = ies.firstOrNull { it.id == BssLoadParser.ELEMENT_ID }?.let { BssLoadParser.parse(it.bytes) }
        val secTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { securityTypes.toList() }.getOrNull() else null
        val mlo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) runCatching {
            Triple(apMldMacAddress?.toString(), apMloLinkId.takeIf { it >= 0 }, affiliatedMloLinks.size.takeIf { it > 0 })
        }.getOrNull() else null
        return WifiApReading(
            ssid = unquote(name),
            bssid = BSSID.orEmpty(),
            rssiDbm = Dbm(level),
            freqMhz = Mhz(frequency.toDouble()),
            channelWidthCode = channelWidth,
            centerFreq0Mhz = centerFreq0,
            centerFreq1Mhz = centerFreq1,
            standardCode = wifiStandard,
            capabilities = capabilities.orEmpty(),
            scanTimestampUs = timestamp,
            is80211mcResponder = is80211mcResponder(),
            is80211azResponder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                runCatching { is80211azNtbResponder }.getOrDefault(false),
            bssLoadStationCount = load?.stationCount,
            bssLoadUtilizationRaw = load?.utilizationRaw,
            ies = ies,
            securityTypes = secTypes,
            apMldMac = mlo?.first,
            apMloLinkId = mlo?.second,
            affiliatedMloLinks = mlo?.third,
            passpoint = isPasspointNetwork,
            operatorFriendlyName = @Suppress("DEPRECATION") operatorFriendlyName?.toString()?.takeIf { it.isNotBlank() },
            venueName = @Suppress("DEPRECATION") venueName?.toString()?.takeIf { it.isNotBlank() },
        )
    }

    private companion object {
        const val INVALID_RSSI = -127
        const val REDACTED_BSSID = "02:00:00:00:00:00"
        const val UNKNOWN_SSID = "<unknown ssid>"

        /** Strips one pair of surrounding quotes; the empty string stays empty (hidden network). */
        fun unquote(s: String?): String? =
            if (s != null && s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1) else s

        fun cleanSsid(s: String?): String? = unquote(s)?.takeIf { it != UNKNOWN_SSID }
    }
}

/** IP layer of a network (Wi-Fi link card and the cellular Network sub-view). */
internal fun netInfoOf(caps: NetworkCapabilities, lp: LinkProperties?): WifiNetInfo {
    val addrs = lp?.linkAddresses.orEmpty()
    return WifiNetInfo(
        interfaceName = lp?.interfaceName,
        ipv4 = addrs.filter { it.address is Inet4Address }.map { "${it.address.hostAddress}/${it.prefixLength}" },
        ipv6 = addrs.filter { it.address is Inet6Address }.map { "${it.address.hostAddress}/${it.prefixLength}" },
        gateways = lp?.routes.orEmpty().filter { it.isDefaultRoute && it.gateway != null }.mapNotNull { it.gateway?.hostAddress }.distinct(),
        dnsServers = lp?.dnsServers.orEmpty().mapNotNull { it.hostAddress },
        privateDnsActive = lp?.isPrivateDnsActive,
        privateDnsServer = lp?.privateDnsServerName,
        domains = lp?.domains?.takeIf { it.isNotBlank() },
        mtu = lp?.mtu?.takeIf { it > 0 },
        dhcpServer = lp?.dhcpServerAddress?.hostAddress,
        nat64Prefix = lp?.nat64Prefix?.toString(),
        validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        captivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
        notMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        estDownKbps = caps.linkDownstreamBandwidthKbps.takeIf { it > 0 },
        estUpKbps = caps.linkUpstreamBandwidthKbps.takeIf { it > 0 },
        signalStrength = caps.signalStrength.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED },
    )
}
