package com.rfwalker.core.cellular

import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.CarrierConfigEntry
import com.rfwalker.core.model.CellularPhoneCaps
import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.EmergencyNumberInfo
import com.rfwalker.core.model.PhoneNumberStatus
import com.rfwalker.core.model.SimDetails

/**
 * Label / value rows for the build 11 parts of the SIM chip and the Phone sub-view. A null value means the platform
 * did not give it ("Show empty fields" reveals it as "—"). Derived text only.
 */
object CellularInfoRows {
    private fun yn(v: Boolean?) = when (v) { true -> "yes"; false -> "no"; null -> null }
    private fun onOff(v: Boolean?) = when (v) { true -> "on"; false -> "off"; null -> null }

    private fun named(name: String?, id: Int?): String? = when {
        name.isNullOrBlank() && id == null -> null
        name.isNullOrBlank() -> "ID $id"
        id == null -> name
        else -> "$name ($id)"
    }

    private fun operator(name: String?, numeric: String?, country: String?): String? = listOfNotNull(
        name?.takeIf { it.isNotBlank() },
        numeric?.takeIf { it.isNotBlank() }?.let { CellularRows.plmn(it) },
        iso(country),
    ).joinToString(" · ").ifEmpty { null }

    /** SIM and carrier info (Task 5). */
    fun sim(d: SimDetails): List<Pair<String, String?>> = buildList {
        add(
            "Phone number" to when (d.phoneNumberStatus) {
                PhoneNumberStatus.OK -> d.phoneNumber?.takeIf { it.isNotBlank() }
                PhoneNumberStatus.NO_PERMISSION -> "$MISSING (permission not given)"
                PhoneNumberStatus.EMPTY, PhoneNumberStatus.ERROR -> null
            },
        )
        add("SIM state" to d.simState?.let { CellularInfoLabels.simState(it) })
        add("Carrier (Android ID)" to (named(d.simCarrierName, d.simCarrierId) ?: d.carrierId?.let { "ID $it" }))
        add(
            "MVNO / specific carrier" to when {
                d.simSpecificCarrierId == null && d.simSpecificCarrierName.isNullOrBlank() -> null
                d.simSpecificCarrierId != null && d.simSpecificCarrierId == d.simCarrierId -> "same as carrier"
                else -> named(d.simSpecificCarrierName, d.simSpecificCarrierId)
            },
        )
        add("SIM operator" to operator(d.simOperatorName, d.simOperator, d.simCountryIso))
        add("Network operator" to operator(d.networkOperatorName, d.networkOperator, d.networkCountryIso))
        add("Roaming (network)" to yn(d.networkRoaming))
        add(
            "Data roaming" to listOfNotNull(
                d.dataRoamingSetting?.let { CellularInfoLabels.dataRoamingSetting(it) + " (setting)" },
                onOff(d.dataRoamingEnabled),
            ).joinToString(" · ").ifEmpty { null },
        )
        add("Network selection" to d.networkSelectionMode?.let { CellularInfoLabels.networkSelection(it) })
        add("Usage setting" to d.usageSetting?.let { CellularInfoLabels.usageSetting(it) })
        add("Services" to d.serviceCapabilities.ifEmpty { null }?.let { CellularInfoLabels.serviceCapabilities(it) })
        add(
            "Card" to listOfNotNull(
                d.cardId?.let { "card $it" },
                d.portIndex?.let { "port $it" },
                d.subscriptionType?.let { CellularInfoLabels.subscriptionType(it) },
            ).joinToString(" · ").ifEmpty { null },
        )
        add("Country (subscription)" to iso(d.countryIso))
        add("Opportunistic" to yn(d.opportunistic))
        add("In a subscription group" to yn(d.inGroup))
    }

    private fun tech(v: Int?) = v?.let { RegistrationLabels.technology(it) }

    /** Data and call state (Task 6). */
    fun data(d: DataInfo?, subscriptionId: Int): List<Pair<String, String?>> = buildList {
        add(
            "Data connection" to d?.dataState?.let { s ->
                listOfNotNull(CellularInfoLabels.dataState(s), tech(d.dataNetworkType)).joinToString(" · ")
            },
        )
        add("Data activity" to d?.dataActivity?.let { CellularInfoLabels.dataActivity(it) })
        add("Call" to d?.callState?.let { CellularInfoLabels.callState(it) })
        add(
            "Data in use on" to d?.activeDataSubId?.let {
                if (it == subscriptionId) "this SIM" else "subId $it (another SIM)"
            },
        )
        add("Mobile data (user switch)" to onOff(d?.userMobileDataEnabled))
        add(
            "Voice / data network now" to if (d?.voiceNetworkTypeNow == null && d?.dataNetworkTypeNow == null) null
            else "${tech(d.voiceNetworkTypeNow) ?: MISSING} / ${tech(d.dataNetworkTypeNow) ?: MISSING}",
        )
        add("Data enabled" to yn(d?.dataEnabled))
    }

    /** Carrier config (Task 8): every chosen key, raw value (5G modes decoded). */
    fun carrierConfig(entries: List<CarrierConfigEntry>): List<Pair<String, String?>> =
        entries.map { e ->
            CarrierConfigKeys.labelOf(e.key) to e.value?.let { if (it.isEmpty()) "(empty)" else CarrierConfigKeys.label(e.key, it) }
        }

    /** Emergency numbers (Task 8): number → categories · sources · routing · country · URNs. */
    fun emergency(list: List<EmergencyNumberInfo>): List<Pair<String, String>> = list.map { n ->
        n.number to listOfNotNull(
            CellularInfoLabels.emergencyCategories(n.categories),
            "from " + CellularInfoLabels.emergencySources(n.sources),
            n.routing?.takeIf { it != 0 }?.let { CellularInfoLabels.emergencyRouting(it) + " routing" },
            iso(n.countryIso),
            n.urns.ifEmpty { null }?.joinToString(", "),
        ).joinToString(" · ")
    }

    /** This phone's cellular (Task 9). */
    fun phone(c: CellularPhoneCaps): List<Pair<String, String?>> = buildList {
        add(
            "Modems active / supported" to if (c.activeModemCount == null && c.supportedModemCount == null) null
            else "${c.activeModemCount ?: MISSING} of ${c.supportedModemCount ?: MISSING}",
        )
        add("Phone type" to c.phoneType?.let { CellularInfoLabels.phoneType(it) })
        add("Multi-SIM" to c.multiSimSupport?.let { CellularInfoLabels.multiSim(it) })
        add("Max active SIMs" to c.maxActiveSubscriptions?.toString())
        add(
            "Default SIMs" to listOfNotNull(
                c.defaultVoiceSubId?.let { "voice subId $it" },
                c.defaultSmsSubId?.let { "SMS subId $it" },
                c.defaultDataSubId?.let { "data subId $it" },
            ).joinToString(" · ").ifEmpty { null },
        )
        add("Data in use on (now)" to c.activeDataSubId?.let { "subId $it" })
        add("Voice calls" to yn(c.voiceCapable))
        add("SMS" to yn(c.smsCapable))
        add("Mobile data" to yn(c.dataCapable))
        add("Voice and data at once" to yn(c.concurrentVoiceData))
        add("World phone" to yn(c.worldPhone))
        add("Real-time text (RTT)" to yn(c.rttSupported))
        add("Hearing aid compatible" to yn(c.hearingAidSupported))
        add("Network slicing config" to yn(c.slicingConfigSupported))
        add(
            "Type allocation code (TAC)" to c.typeAllocationCodes.ifEmpty { null }?.withIndex()
                ?.joinToString(" · ") { (i, tac) -> "slot ${i + 1}: ${tac ?: MISSING}" },
        )
    }

    fun features(c: CellularPhoneCaps): List<Pair<String, String?>> =
        c.features.map { (name, has) -> CellularInfoLabels.feature(name) to yn(has) }
}
