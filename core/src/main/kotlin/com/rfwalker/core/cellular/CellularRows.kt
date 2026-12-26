package com.rfwalker.core.cellular

import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.RegistrationEntry
import com.rfwalker.core.model.ServiceInfo
import java.util.Locale

/**
 * Label / value rows for the Cellular Details and SIM sections (build 10). A null value means the platform did not
 * give it; the UI hides those rows behind "Show empty fields" and prints "—" when shown. Derived text only.
 */
object CellularRows {
    private fun yn(v: Boolean?) = when (v) { true -> "yes"; false -> "no"; null -> null }

    /** kHz → "20 MHz" / "1.4 MHz". */
    fun mhz(khz: Int?): String = khz?.let {
        String.format(Locale.ROOT, "%.1f", it / 1000.0).removeSuffix(".0") + " MHz"
    } ?: MISSING

    /** "60202" → "602-02" (MCC is always 3 digits). */
    fun plmn(mccMnc: String): String = if (mccMnc.length in 5..6) "${mccMnc.take(3)}-${mccMnc.drop(3)}" else mccMnc

    fun connection(status: Int?): String? = when (status) {
        null -> null
        SignalExtras.CONNECTION_NONE -> "not serving"
        SignalExtras.CONNECTION_PRIMARY -> "primary serving"
        SignalExtras.CONNECTION_SECONDARY -> "secondary serving"
        else -> "code $status"
    }

    private fun bars(s: CellSignal) = s.level?.let { "$it of 4" }

    private fun withTable(values: String?, table: Int?) =
        values?.let { v -> table?.let { "$v (table $it)" } ?: v }

    private fun csiCqi(s: CellSignal) =
        withTable(s.csiCqiReport.takeIf { it.isNotEmpty() }?.joinToString(", "), s.csiCqiTableIndex)

    /** Extras of one cell from `CellInfo`: connection status, bars, ASU, CQI, TA, operator names, PLMNs, CSG. */
    fun cellExtras(c: CellObservation): List<Pair<String, String?>> {
        val s = c.signal
        val id = c.identity
        val rows = mutableListOf<Pair<String, String?>>()
        rows += "Connection" to connection(c.connectionStatus)
        rows += "Bars" to bars(s)
        rows += "ASU" to s.asu?.toString()
        when (id.rat) {
            Rat.LTE -> {
                rows += "CQI" to withTable(s.cqi?.toString(), s.cqiTableIndex)
                rows += "Timing advance" to s.timingAdvance?.toString()
            }
            Rat.NR -> {
                rows += "CSI-CQI" to csiCqi(s)
                rows += "Timing advance" to s.timingAdvanceMicros?.let { "$it µs" }
            }
            Rat.GSM -> {
                rows += "Timing advance" to s.timingAdvance?.toString()
                rows += "Bit error rate" to s.ber?.toString()
            }
            Rat.UMTS -> Unit
        }
        val names = listOfNotNull(id.operatorLong, id.operatorShort).distinct()
        rows += "Operator (cell)" to names.ifEmpty { null }?.joinToString(" / ")
        rows += "Other PLMNs" to id.additionalPlmns.ifEmpty { null }?.joinToString(", ") { plmn(it) }
        if (id.rat == Rat.LTE || id.rat == Rat.UMTS) {
            rows += "Closed subscriber group" to id.csg?.let { g ->
                listOfNotNull(yn(g.indicator), g.homeNodeBName, g.csgId?.toString()).joinToString(" · ")
            }
        }
        return rows
    }

    /** Extras of one `SignalStrength` leg (5G NSA: the NR leg has no `CellInfo`). */
    fun signalLeg(s: CellSignal, rat: Rat): List<Pair<String, String?>> = buildList {
        add("Bars" to bars(s))
        add("ASU" to s.asu?.toString())
        if (rat == Rat.NR) {
            add("CSI-CQI" to csiCqi(s))
            add("Timing advance" to s.timingAdvanceMicros?.let { "$it µs" })
        }
    }

    private fun component(c: CarrierAggregation.Component) = listOfNotNull(
        c.rat.name + (c.band?.let { if (c.rat == Rat.NR) " n$it" else " B$it" } ?: ""),
        "ch ${c.channel ?: MISSING}",
        c.pci?.let { "PCI $it" },
        c.bandwidthKhz?.let { mhz(it) },
    ).joinToString(" · ")

    fun carrierAggregation(v: CarrierAggregation.View): List<Pair<String, String?>> = buildList {
        v.components.forEachIndexed { i, c ->
            add((if (i == 0) "Primary (PCC)" else "Secondary $i (SCC)") to component(c))
        }
        if (v.unpairedBandwidthsKhz.isNotEmpty()) {
            add(
                "Cell bandwidths" to v.unpairedBandwidthsKhz.joinToString(", ") { mhz(it).removeSuffix(" MHz") } +
                    " MHz (not matched to cells)",
            )
        }
        add("Total bandwidth" to v.totalBandwidthKhz?.let { mhz(it) })
        add(
            "Reported by" to if (!v.isCa) "no carrier aggregation reported" else v.evidence.sorted().joinToString(", ") {
                when (it) {
                    CarrierAggregation.Evidence.OVERRIDE -> "display override"
                    CarrierAggregation.Evidence.SECONDARY_CELL -> "secondary serving cell"
                    CarrierAggregation.Evidence.BANDWIDTHS -> "${v.unpairedBandwidthsKhz.size.takeIf { n -> n > 0 } ?: v.components.size} cell bandwidths"
                }
            },
        )
    }

    private fun entry(e: RegistrationEntry): String = listOfNotNull(
        RegistrationLabels.technology(e.accessNetworkTech),
        e.isRegistered?.let { if (it) "registered" else "not registered" },
        e.networkRegistered?.takeIf { it != e.isRegistered }?.let { if (it) "network: registered" else "network: not registered" },
        e.isRoaming?.let { if (it) "roaming" else "not roaming" },
        e.networkRoaming?.takeIf { it != e.isRoaming }?.let { if (it) "network: roaming" else "network: not roaming" },
        "searching".takeIf { e.isSearching == true || e.networkSearching == true },
        e.availableServices.ifEmpty { null }?.let { RegistrationLabels.services(it) },
        e.registeredPlmn?.let { "PLMN ${plmn(it)}" },
        e.rejectCause?.let { "reject cause $it" },
        "satellite".takeIf { e.nonTerrestrial == true },
    ).joinToString(" · ")

    /** The SIM section, registration part: `ServiceState` and each `NetworkRegistrationInfo`. */
    fun registration(sv: ServiceInfo?, displayNetworkType: Int?): List<Pair<String, String?>> = buildList {
        add("State" to sv?.state?.let { RegistrationLabels.serviceState(it) })
        val names = listOfNotNull(sv?.operatorName, sv?.operatorShort).distinct().joinToString(" / ")
        val numeric = sv?.operatorNumeric?.let { plmn(it) }
        add("Network" to listOfNotNull(names.ifEmpty { null }, numeric).joinToString(" · ").ifEmpty { null })
        add("Roaming" to yn(sv?.roaming))
        add("Network selection" to sv?.isManualSelection?.let { if (it) "manual" else "automatic" })
        add("Searching" to yn(sv?.isSearching))
        add("Primary channel" to sv?.channelNumber?.toString())
        add("Duplex" to sv?.duplexMode?.let { RegistrationLabels.duplex(it) })
        add("Satellite (NTN)" to yn(sv?.nonTerrestrial))
        add("Network type (display info)" to displayNetworkType?.let { RegistrationLabels.technology(it) })
        sv?.registrations.orEmpty().forEach { e ->
            val key = listOfNotNull(
                e.domain?.let { RegistrationLabels.domain(it) },
                e.transport?.let { RegistrationLabels.transport(it) },
            ).joinToString(" · ").ifEmpty { "Registration" }
            add(key to entry(e))
        }
    }
}
