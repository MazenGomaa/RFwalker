package com.rfwalker.app.radio.cellular

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TelephonyNetworkSpecifier
import android.net.TrafficStats
import android.os.Build
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.rfwalker.app.radio.wifi.netInfoOf
import com.rfwalker.core.cellular.CarrierConfigKeys
import com.rfwalker.core.cellular.CellularInfoLabels
import com.rfwalker.core.cellular.ConfigValues
import com.rfwalker.core.model.CarrierConfigEntry
import com.rfwalker.core.model.CellularPhoneCaps
import com.rfwalker.core.model.EmergencyNumberInfo
import com.rfwalker.core.model.IfaceCounters
import com.rfwalker.core.model.MobileNetwork
import com.rfwalker.core.model.PhoneNumberStatus
import com.rfwalker.core.model.SimDetails
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/** One getter; a refusal or a missing method gives null ("—"). */
private inline fun <T> safe(f: () -> T): T? = try { f() } catch (_: Throwable) { null }

private fun String?.clean(): String? = this?.takeIf { it.isNotBlank() }

private fun subId(v: Int?): Int? = v?.takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID && it >= 0 }

private fun intOrNull(v: Int?): Int? = v?.takeIf { it != TelephonyManager.UNKNOWN_CARRIER_ID && it >= 0 }

/** Public SDK only. */
@Singleton
class AndroidCellularInfoGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : CellularInfoGateway {
    private val executor: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "rfw-cell-info").apply { isDaemon = true } }
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val subscriptions = context.getSystemService(SubscriptionManager::class.java)
    private val carrierConfig = context.getSystemService(CarrierConfigManager::class.java)

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    @Suppress("MissingPermission", "DEPRECATION")
    override fun simDetails(subscriptionId: Int): SimDetails? {
        val s = safe { subscriptions.getActiveSubscriptionInfo(subscriptionId) } ?: return null
        val tm = telephony.createForSubscriptionId(subscriptionId)
        val t = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val (number, numberStatus) = when {
            !granted(Manifest.permission.READ_PHONE_NUMBERS) -> null to PhoneNumberStatus.NO_PERMISSION
            else -> try {
                val n = if (t) subscriptions.getPhoneNumber(subscriptionId) else s.number
                if (n.isNullOrBlank()) null to PhoneNumberStatus.EMPTY else n to PhoneNumberStatus.OK
            } catch (_: Throwable) {
                null to PhoneNumberStatus.ERROR
            }
        }
        return SimDetails(
            subscriptionId = subscriptionId,
            slotIndex = s.simSlotIndex,
            carrierId = intOrNull(safe { s.carrierId }),
            countryIso = safe { s.countryIso }.clean(),
            cardId = safe { s.cardId }?.takeIf { it >= 0 },
            portIndex = if (t) safe { s.portIndex }?.takeIf { it >= 0 } else null,
            dataRoamingSetting = safe { s.dataRoaming },
            usageSetting = if (t) safe { s.usageSetting } else null,
            opportunistic = safe { s.isOpportunistic },
            inGroup = safe { s.groupUuid != null },
            subscriptionType = safe { s.subscriptionType },
            serviceCapabilities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                safe { s.serviceCapabilities.sorted() }.orEmpty()
            } else emptyList(),
            simState = safe { tm.simState },
            simCarrierId = intOrNull(safe { tm.simCarrierId }),
            simCarrierName = safe { tm.simCarrierIdName?.toString() }.clean(),
            simSpecificCarrierId = intOrNull(safe { tm.simSpecificCarrierId }),
            simSpecificCarrierName = safe { tm.simSpecificCarrierIdName?.toString() }.clean(),
            simOperator = safe { tm.simOperator }.clean(),
            simOperatorName = safe { tm.simOperatorName }.clean(),
            simCountryIso = safe { tm.simCountryIso }.clean(),
            networkOperator = safe { tm.networkOperator }.clean(),
            networkOperatorName = safe { tm.networkOperatorName }.clean(),
            networkCountryIso = safe { tm.networkCountryIso }.clean(),
            networkRoaming = safe { tm.isNetworkRoaming },
            dataRoamingEnabled = safe { tm.isDataRoamingEnabled },
            networkSelectionMode = safe { tm.networkSelectionMode },
            phoneNumber = number,
            phoneNumberStatus = numberStatus,
            rawDump = safe { s.toString() },
        )
    }

    @Suppress("MissingPermission", "DEPRECATION")
    override fun carrierConfig(subscriptionId: Int): List<CarrierConfigEntry>? {
        val keys = CarrierConfigKeys.all.map { it.key }
        val bundle = safe {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                carrierConfig.getConfigForSubId(subscriptionId, *keys.toTypedArray())
            } else {
                carrierConfig.getConfigForSubId(subscriptionId)
            }
        } ?: return null
        return keys.map { k -> CarrierConfigEntry(k, safe { if (bundle.containsKey(k)) ConfigValues.format(bundle.get(k)) else null }) }
    }

    @Suppress("MissingPermission")
    override fun emergencyNumbers(): Map<Int, List<EmergencyNumberInfo>>? = safe {
        telephony.emergencyNumberList.mapValues { (_, list) ->
            list.map { n ->
                EmergencyNumberInfo(
                    number = n.number,
                    countryIso = n.countryIso.orEmpty(),
                    mnc = n.mnc.orEmpty(),
                    categories = safe { n.emergencyServiceCategories.toList() }.orEmpty(),
                    sources = safe { n.emergencyNumberSources.toList() }.orEmpty(),
                    routing = safe { n.emergencyCallRouting },
                    urns = safe { n.emergencyUrns.toList() }.orEmpty(),
                )
            }
        }
    }

    @Suppress("MissingPermission", "DEPRECATION")
    override fun phoneCaps(): CellularPhoneCaps {
        val sdk = Build.VERSION.SDK_INT
        val supported = safe { telephony.supportedModemCount }
        val pm = context.packageManager
        // Feature names added in API 33 do not exist before it: "—" rather than a misleading "no".
        val since33 = setOf(
            PackageManager.FEATURE_TELEPHONY_RADIO_ACCESS, PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION,
            PackageManager.FEATURE_TELEPHONY_CALLING, PackageManager.FEATURE_TELEPHONY_DATA,
            PackageManager.FEATURE_TELEPHONY_MESSAGING, PackageManager.FEATURE_TELEPHONY_EUICC_MEP,
        )
        return CellularPhoneCaps(
            activeModemCount = safe { telephony.activeModemCount },
            supportedModemCount = supported,
            phoneType = safe { telephony.phoneType },
            voiceCapable = safe { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) telephony.isDeviceVoiceCapable else telephony.isVoiceCapable },
            smsCapable = safe { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) telephony.isDeviceSmsCapable else telephony.isSmsCapable },
            dataCapable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) safe { telephony.isDataCapable } else null,
            concurrentVoiceData = safe { telephony.isConcurrentVoiceAndDataSupported },
            multiSimSupport = safe { telephony.isMultiSimSupported },
            worldPhone = safe { telephony.isWorldPhone },
            rttSupported = safe { telephony.isRttSupported },
            hearingAidSupported = safe { telephony.isHearingAidCompatibilitySupported },
            slicingConfigSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                safe { telephony.isRadioInterfaceCapabilitySupported(TelephonyManager.CAPABILITY_SLICING_CONFIG_SUPPORTED) }
            } else null,
            typeAllocationCodes = (0 until (supported ?: 0)).map { slot -> safe { telephony.getTypeAllocationCode(slot) }.clean() },
            maxActiveSubscriptions = safe { subscriptions.activeSubscriptionInfoCountMax },
            defaultVoiceSubId = subId(safe { SubscriptionManager.getDefaultVoiceSubscriptionId() }),
            defaultSmsSubId = subId(safe { SubscriptionManager.getDefaultSmsSubscriptionId() }),
            defaultDataSubId = subId(safe { SubscriptionManager.getDefaultDataSubscriptionId() }),
            activeDataSubId = subId(safe { SubscriptionManager.getActiveDataSubscriptionId() }),
            features = CellularInfoLabels.featureNames.associateWith { name ->
                if (name in since33 && sdk < Build.VERSION_CODES.TIRAMISU) null else safe { pm.hasSystemFeature(name) }
            },
        )
    }

    override fun observeChanges(onChange: () -> Unit): AutoCloseable {
        val subs = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() = onChange()
        }
        safe { subscriptions.addOnSubscriptionsChangedListener(executor, subs) }
        val config: CarrierConfigManager.CarrierConfigChangeListener? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                CarrierConfigManager.CarrierConfigChangeListener { _, _, _, _ -> onChange() }.also { l ->
                    safe { carrierConfig.registerCarrierConfigChangeListener(executor, l) }
                }
            } else null
        return AutoCloseable {
            safe { subscriptions.removeOnSubscriptionsChangedListener(subs) }
            if (config != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                safe { carrierConfig.unregisterCarrierConfigChangeListener(config) }
            }
        }
    }
}

/** Listen-only `NetworkCallback` for cellular internet networks, plus `TrafficStats` counters. */
@Singleton
class AndroidMobileNetworkGateway @Inject constructor(
    @ApplicationContext context: Context,
) : MobileNetworkGateway {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    override fun observe(onChange: (List<MobileNetwork>) -> Unit): AutoCloseable {
        val caps = LinkedHashMap<Network, NetworkCapabilities>()
        val props = HashMap<Network, LinkProperties>()
        val lock = Any()
        fun emit() {
            val list = synchronized(lock) { caps.map { (n, c) -> map(c, props[n]) } }
            onChange(list)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, nc: NetworkCapabilities) {
                synchronized(lock) { caps[network] = nc }; emit()
            }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                synchronized(lock) { props[network] = lp }; emit()
            }
            override fun onLost(network: Network) {
                synchronized(lock) { caps.remove(network); props.remove(network) }; emit()
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivity.registerNetworkCallback(request, callback)
        return AutoCloseable { safe { connectivity.unregisterNetworkCallback(callback) } }
    }

    private fun map(c: NetworkCapabilities, lp: LinkProperties?) = MobileNetwork(
        subscriptionId = safe { (c.networkSpecifier as? TelephonyNetworkSpecifier)?.subscriptionId }?.let { subId(it) },
        net = netInfoOf(c, lp),
        notRoaming = safe { c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING) },
        notCongested = safe { c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED) },
        notSuspended = safe { c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED) },
        temporarilyNotMetered = safe { c.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED) },
    )

    private fun counter(v: Long): Long? = v.takeIf { it != TrafficStats.UNSUPPORTED.toLong() && it >= 0 }

    override fun counters(interfaceName: String): IfaceCounters? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) safe {
            IfaceCounters(interfaceName, counter(TrafficStats.getRxBytes(interfaceName)), counter(TrafficStats.getTxBytes(interfaceName)))
        } else null

    override fun totalMobile(): IfaceCounters? = safe {
        IfaceCounters(TOTAL_MOBILE, counter(TrafficStats.getMobileRxBytes()), counter(TrafficStats.getMobileTxBytes()))
    }

    companion object {
        const val TOTAL_MOBILE = "mobile (all)"
    }
}
