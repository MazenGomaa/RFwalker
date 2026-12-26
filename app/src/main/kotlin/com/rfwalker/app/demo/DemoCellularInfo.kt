package com.rfwalker.app.demo

import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.cellular.AndroidMobileNetworkGateway
import com.rfwalker.app.radio.cellular.CellularInfoGateway
import com.rfwalker.app.radio.cellular.MobileNetworkGateway
import com.rfwalker.core.cellular.CarrierConfigKeys
import com.rfwalker.core.cellular.CellularInfoLabels
import com.rfwalker.core.model.CarrierConfigEntry
import com.rfwalker.core.model.CellularPhoneCaps
import com.rfwalker.core.model.EmergencyNumberInfo
import com.rfwalker.core.model.IfaceCounters
import com.rfwalker.core.model.MobileNetwork
import com.rfwalker.core.model.PhoneNumberStatus
import com.rfwalker.core.model.SimDetails
import com.rfwalker.core.model.WifiNetInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Fake SIM / carrier / phone values for demo mode (subIds 1 and 2, as in `DemoCellularSource`). */
@Singleton
class DemoCellularInfoGateway @Inject constructor() : CellularInfoGateway {
    override fun simDetails(subscriptionId: Int): SimDetails? {
        if (subscriptionId !in 1..2) return null
        val a = subscriptionId == 1
        val plmn = if (a) "00101" else "00102"
        val name = if (a) "Demo Carrier A" else "Demo Carrier B"
        return SimDetails(
            subscriptionId = subscriptionId, slotIndex = subscriptionId - 1, carrierId = 9000 + subscriptionId,
            countryIso = "xx", cardId = subscriptionId - 1, portIndex = 0, dataRoamingSetting = 0, usageSetting = if (a) 3 else 2,
            opportunistic = false, inGroup = false, subscriptionType = 0, serviceCapabilities = listOf(1, 2, 3),
            simState = 5, simCarrierId = 9000 + subscriptionId, simCarrierName = name,
            simSpecificCarrierId = if (a) 9001 else 9102, simSpecificCarrierName = if (a) name else "Demo MVNO",
            simOperator = plmn, simOperatorName = name, simCountryIso = "xx", networkOperator = plmn,
            networkOperatorName = name, networkCountryIso = "xx", networkRoaming = false, dataRoamingEnabled = false,
            networkSelectionMode = 1,
            phoneNumber = if (a) "+000 100 0001" else null,
            phoneNumberStatus = if (a) PhoneNumberStatus.OK else PhoneNumberStatus.EMPTY,
            rawDump = "demo SubscriptionInfo",
        )
    }

    override fun carrierConfig(subscriptionId: Int): List<CarrierConfigEntry> = CarrierConfigKeys.all.map { k ->
        CarrierConfigEntry(
            k.key,
            when {
                k.key == CarrierConfigKeys.NR_AVAILABILITIES -> if (subscriptionId == 1) "[1, 2]" else "[1]"
                k.key.endsWith("_bool") -> (k.key.hashCode() % 3 != 0).toString()
                k.key.startsWith("5g_nr_ssrsrp") -> "[-110, -90, -80, -65]"
                k.key.endsWith("_int_array") -> "[-20, -15, -10, -5]"
                k.key == "carrier_name_string" -> ""
                k.key == "carrier_config_version_string" -> null
                else -> null
            },
        )
    }

    override fun emergencyNumbers(): Map<Int, List<EmergencyNumberInfo>> = mapOf(
        1 to listOf(
            EmergencyNumberInfo("112", "xx", "", listOf(0), listOf(16), 1, emptyList()),
            EmergencyNumberInfo("911", "xx", "", listOf(0), listOf(16), 1, emptyList()),
            EmergencyNumberInfo("122", "xx", "", listOf(1), listOf(2, 4), 1, emptyList()),
            EmergencyNumberInfo("123", "xx", "", listOf(2), listOf(4), 2, emptyList()),
            EmergencyNumberInfo("180", "xx", "", listOf(4), listOf(1), 0, listOf("urn:service:sos.fire")),
        ),
        2 to listOf(EmergencyNumberInfo("112", "xx", "", listOf(0), listOf(16), 1, emptyList())),
    )

    override fun phoneCaps() = CellularPhoneCaps(
        activeModemCount = 2, supportedModemCount = 2, phoneType = 1, voiceCapable = true, smsCapable = true,
        dataCapable = true, concurrentVoiceData = true, multiSimSupport = 0, worldPhone = true, rttSupported = true,
        hearingAidSupported = true, slicingConfigSupported = false, typeAllocationCodes = listOf("00000001", null),
        maxActiveSubscriptions = 2, defaultVoiceSubId = 2, defaultSmsSubId = 2, defaultDataSubId = 1, activeDataSubId = 1,
        features = CellularInfoLabels.featureNames.associateWith { !it.endsWith("cdma") && !it.endsWith("mbms") },
    )

    override fun observeChanges(onChange: () -> Unit) = AutoCloseable { }
}

/** Fake data network on demo SIM 1 with moving byte counters. */
@Singleton
class DemoMobileNetworkGateway @Inject constructor(@AppScope private val scope: CoroutineScope) : MobileNetworkGateway {
    private var rx = 50_000_000L
    private var tx = 4_000_000L

    override fun observe(onChange: (List<MobileNetwork>) -> Unit): AutoCloseable {
        val job = scope.launch {
            delay(300)
            onChange(
                listOf(
                    MobileNetwork(
                        subscriptionId = 1,
                        net = WifiNetInfo(
                            interfaceName = "rmnet_data0", ipv4 = listOf("10.64.12.7/30"),
                            ipv6 = listOf("2001:db8:10::7/64"), dnsServers = listOf("10.64.0.1", "2001:db8::53"),
                            privateDnsActive = true, privateDnsServer = null, mtu = 1430, validated = true,
                            notMetered = false, estDownKbps = 42_000, estUpKbps = 8_000,
                        ),
                        notRoaming = true, notCongested = true, notSuspended = true, temporarilyNotMetered = false,
                    ),
                ),
            )
        }
        return AutoCloseable { job.cancel() }
    }

    @Synchronized
    override fun counters(interfaceName: String): IfaceCounters {
        rx += Random.nextLong(20_000, 900_000)
        tx += Random.nextLong(2_000, 90_000)
        return IfaceCounters(interfaceName, rx, tx)
    }

    @Synchronized
    override fun totalMobile() = IfaceCounters(AndroidMobileNetworkGateway.TOTAL_MOBILE, rx + 1_000_000, tx + 100_000)
}
