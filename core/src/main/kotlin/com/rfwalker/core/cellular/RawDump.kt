package com.rfwalker.core.cellular

import com.rfwalker.core.model.CarrierConfigEntry
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellularPhoneCaps
import com.rfwalker.core.model.EmergencyNumberInfo
import com.rfwalker.core.model.SimDetails
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import java.time.Instant

/**
 * Plain-text dump of what the platform delivered, per SIM, with the platform's own `toString()` for every cell.
 * It also shows which SIM each delivered cell was assigned to, which answers "does a per-SIM manager return the
 * other modem's cells?" (13-open-questions.md, unknown 1). Saved dumps become test fixtures.
 */
object RawDump {
    fun format(wallMs: Long, elapsedNs: Long, items: List<SimCellReading>, demo: Boolean): String = buildString {
        appendLine("RF Walker cellular raw dump")
        appendLine("Wall clock: ${Instant.ofEpochMilli(wallMs)}  (wallMs=$wallMs)")
        appendLine("Elapsed realtime: $elapsedNs ns")
        if (demo) appendLine("DEMO MODE: values below are fake and must not be used as fixtures")
        appendLine("SIMs: ${items.size}")

        val owner = HashMap<com.rfwalker.core.model.CellIdentity, Int>()
        for (sim in items) for (c in sim.cells) owner[c.identity] = sim.subscriptionId

        for (sim in items.sortedBy { it.slotIndex }) {
            appendLine()
            appendLine("===== SIM subId=${sim.subscriptionId} slotIndex=${sim.slotIndex} =====")
            appendLine("Carrier: ${sim.carrier ?: "-"}   PLMN: ${sim.simPlmn?.let { "${it.mcc}-${it.mnc}" } ?: "-"}   Data SIM: ${if (sim.isDataSim) "yes" else "no"}")
            val sv = sim.service
            appendLine(
                "Service: " + if (sv == null) "not received yet" else
                    "inService=${sv.inService} roaming=${sv.roaming} operator=${sv.operatorName ?: "-"}",
            )
            appendLine("Display override: ${sim.displayOverride}")
            appendLine(
                "Display network type: " +
                    (sim.displayNetworkType?.let { "$it (${RegistrationLabels.technology(it)})" } ?: "not received yet"),
            )
            appendLine(
                "Data: " + (sim.data?.let { d ->
                    fun c(v: Int?, label: (Int) -> String) = v?.let { "$it (${label(it)})" } ?: "-"
                    "state=${c(d.dataState, CellularInfoLabels::dataState)} type=${c(d.dataNetworkType, RegistrationLabels::technology)} " +
                        "activity=${c(d.dataActivity, CellularInfoLabels::dataActivity)} call=${c(d.callState, CellularInfoLabels::callState)} " +
                        "activeDataSubId=${d.activeDataSubId ?: "-"} userMobileData=${d.userMobileDataEnabled ?: "-"} " +
                        "voiceTypeNow=${d.voiceNetworkTypeNow ?: "-"} dataTypeNow=${d.dataNetworkTypeNow ?: "-"} dataEnabled=${d.dataEnabled ?: "-"}"
                } ?: "not received yet"),
            )
            sv?.rawDump?.let { appendLine("ServiceState: $it") }
            sv?.registrations?.forEachIndexed { i, r -> appendLine("  registration [${i + 1}] ${r.rawDump}") }
            appendLine("SignalStrength: ${sim.rawSignalStrength ?: "not received yet"}")
            appendLine("SignalStrength timestamp: ${sim.signalTimestampMillis?.let { "$it ms" } ?: "-"}")
            if (sim.signalLegs.isEmpty()) appendLine("SignalStrength legs: none")
            sim.signalLegs.forEachIndexed { i, leg -> appendLine("SignalStrength leg ${i + 1} ${leg.rat}: ${leg.signal}") }
            val delivered = sim.deliveredCells
            appendLine("Cells delivered by this SIM's callbacks: ${delivered.size}")
            val registeredPlmns = delivered.filter { it.isRegistered }.map { c -> c.identity.plmn?.let { "${it.mcc}-${it.mnc}" } ?: "?" }
            appendLine("  registered: ${delivered.count { it.isRegistered }}  (PLMNs: ${registeredPlmns.distinct().ifEmpty { listOf("-") }.joinToString()})")
            delivered.forEachIndexed { i, c -> appendCell(i + 1, c, owner[c.identity], elapsedNs) }
        }
    }

    /**
     * Values read on demand (SIM chip, Phone sub-view): `SubscriptionInfo.toString()` and getters per SIM, the carrier
     * config keys, this phone's capabilities and the emergency numbers.
     */
    fun formatInfo(
        sims: List<SimDetails>,
        configs: Map<Int, List<CarrierConfigEntry>?>,
        phone: CellularPhoneCaps?,
        emergency: Map<Int, List<EmergencyNumberInfo>>?,
    ): String = buildString {
        appendLine()
        appendLine("===== On-demand cellular info =====")
        for (s in sims.sortedBy { it.slotIndex }) {
            appendLine("SubscriptionInfo subId=${s.subscriptionId}: ${s.rawDump ?: "-"}")
            appendLine("  getters: ${s.copy(rawDump = null, phoneNumber = if (s.phoneNumber != null) "(hidden in dump)" else null)}")
        }
        for ((subId, entries) in configs.toSortedMap()) {
            if (entries == null) { appendLine("Carrier config subId=$subId: not available"); continue }
            appendLine("Carrier config subId=$subId:")
            entries.forEach { appendLine("  ${it.key} = ${it.value ?: "(absent)"}") }
        }
        appendLine("Phone: ${phone ?: "not read yet"}")
        if (emergency == null) appendLine("Emergency numbers: not available")
        emergency?.toSortedMap()?.forEach { (subId, list) ->
            appendLine("Emergency numbers subId=$subId:")
            list.forEach { appendLine("  ${it.number} categories=${it.categories} sources=${it.sources} routing=${it.routing ?: "-"} country=${it.countryIso} mnc=${it.mnc} urns=${it.urns}") }
        }
    }

    private fun StringBuilder.appendCell(index: Int, c: CellObservation, assignedTo: Int?, elapsedNs: Long) {
        val age = c.measuredElapsedNs?.let { "${((elapsedNs - it) / 1_000_000).coerceAtLeast(0)} ms old" } ?: "age unknown"
        appendLine("  [$index] ${c.identity.rat} registered=${c.isRegistered} -> ${assignedTo?.let { "assigned to SIM subId=$it" } ?: "unassigned"}; $age")
        appendLine("      ${c.rawDump}")
        appendLine("      parsed: ${parsed(c)}")
    }

    /**
     * The platform's toString() masks cell IDs, PCI, TAC and channel as [****], so the dump also prints the values
     * read through the getters, plus what our tables derive from them. A mismatch between the API's reported band
     * and the table band means a table row is wrong.
     */
    private fun mhz(v: Double) = String.format(java.util.Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')

    fun parsed(c: CellObservation): String {
        val id = c.identity
        val parts = mutableListOf<String>()
        parts.add("plmn=${id.plmn?.let { "${it.mcc}-${it.mnc}" } ?: "-"}")
        parts.add("area=${id.areaCode ?: "-"}")
        parts.add("cell=${id.cellId ?: "-"}")
        parts.add("pci=${id.pci ?: "-"}")
        parts.add("channel=${id.channel ?: "-"}")
        parts.add("bandwidthKhz=${id.bandwidthKhz ?: "-"}")
        parts.add("reportedBands=${id.bands}")
        parts.add("connection=${c.connectionStatus ?: "-"}")
        if (id.additionalPlmns.isNotEmpty()) parts.add("additionalPlmns=${id.additionalPlmns}")
        id.csg?.let { parts.add("csg=$it") }
        val ch = id.channel
        when (id.rat) {
            Rat.LTE -> {
                id.cellId?.let { ci -> CellIds.lte(ci.toInt()).let { parts.add("eNB=${it.enb} sector=${it.sector}") } }
                val t = ch?.let { Earfcn.lookup(it) }
                parts.add(
                    if (t == null) "table: none" else
                        "table: band ${t.band} DL ${mhz(t.dlMhz.value)} MHz" + (if (id.bands.isNotEmpty() && t.band !in id.bands) " MISMATCH with reported bands" else ""),
                )
            }
            Rat.NR -> {
                id.cellId?.let { nci -> CellIds.nr(nci).let { parts.add("gNB=${it.gnb} cell=${it.cell} (24-bit gNB ID assumed)") } }
                val f = ch?.let { NrArfcn.frequencyMhz(it) }
                parts.add(if (f == null) "table: none" else "table: ${mhz(f.value)} MHz, band candidates ${NrArfcn.bandCandidates(ch)}")
            }
            Rat.UMTS -> {
                val t = ch?.let { Uarfcn.lookup(it) }
                parts.add(if (t == null) "table: none" else "table: band ${t.band} DL ${mhz(t.dlMhz.value)} MHz")
            }
            Rat.GSM -> {
                val cands = ch?.let { GsmArfcn.candidates(it) }.orEmpty()
                parts.add(if (cands.isEmpty()) "table: none" else "table: " + cands.joinToString(" or ") { "${it.band.label} DL ${mhz(it.dlMhz.value)} MHz" })
            }
        }
        val sg = c.signal
        parts.add(
            "plausible: " + listOfNotNull(
                Metrics.primary(id.rat, sg), *Metrics.secondary(id.rat, sg).toTypedArray(),
            ).joinToString(" ") { "${it.kind.name}=${Plausibility.isPlausible(it)}" }.ifEmpty { "n/a" },
        )
        parts.add("signal: rsrp=${sg.rsrpDbm?.value} rsrq=${sg.rsrqDb?.value} sinr=${sg.sinrDb?.value} rssi=${sg.rssiDbm?.value} rscp=${sg.rscpDbm?.value} ecno=${sg.ecNoDb?.value}")
        return parts.joinToString("; ")
    }
}
