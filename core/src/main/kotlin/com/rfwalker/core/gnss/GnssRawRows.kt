package com.rfwalker.core.gnss

import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssAgcReading
import com.rfwalker.core.model.GnssAntenna
import com.rfwalker.core.model.GnssClockReading
import com.rfwalker.core.model.GnssMeasurementEvent
import com.rfwalker.core.model.GnssMeasurementReading
import com.rfwalker.core.model.GnssPhoneInfo
import com.rfwalker.core.model.NavMessageReading
import com.rfwalker.core.model.NmeaSentence
import java.util.Locale

/**
 * Label/value rows for the Measurements and Phone pages and the raw dump. A null value means the platform gave
 * nothing (shown as "—" or hidden behind "Show empty fields"). Derived rows say "(derived)" in the label.
 */
object GnssRawRows {
    private fun f(v: Double?, digits: Int, unit: String = ""): String? =
        v?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, "%.${digits}f", it) + unit }

    /** Signal label like "L5 Q": band name from the frequency plus the code type; MHz when the band is not known. */
    fun signalLabel(m: GnssMeasurementReading): String {
        val name = GnssBands.signalName(m.constellation, m.carrierFreqHz)
            ?: m.carrierFreqHz?.let { String.format(Locale.ROOT, "%.0f MHz", it / 1e6) }
            ?: "—"
        return listOfNotNull(name, m.codeType?.takeIf { it.isNotBlank() }).joinToString(" ")
    }

    fun agcLabel(a: GnssAgcReading): String {
        val c = Constellation.fromCode(a.constellationCode)
        val sig = GnssBands.signalName(c, a.carrierFreqHz.toDouble()) ?: String.format(Locale.ROOT, "%.2f MHz", a.carrierFreqHz / 1e6)
        return "${c.label} $sig"
    }

    fun clockRows(c: GnssClockReading): List<Pair<String, String?>> = listOf(
        "Time" to "${c.timeNanos} ns",
        "Time uncertainty" to f(c.timeUncertaintyNs, 1, " ns"),
        "Full bias" to c.fullBiasNanos?.let { "$it ns" },
        "Bias" to f(c.biasNs, 3, " ns"),
        "Bias uncertainty" to f(c.biasUncertaintyNs, 3, " ns"),
        "Drift" to f(c.driftNsPerS, 3, " ns/s"),
        "Drift uncertainty" to f(c.driftUncertaintyNsPerS, 3, " ns/s"),
        "Leap second" to c.leapSecond?.let { "$it s" },
        "Clock discontinuities" to "${c.hardwareClockDiscontinuityCount}",
        "Elapsed realtime" to c.elapsedRealtimeNs?.let { "$it ns" },
        "Elapsed realtime uncertainty" to f(c.elapsedRealtimeUncertaintyNs, 0, " ns"),
        "ISB reference system" to c.referenceConstellationForIsb?.let { Constellation.fromCode(it).label + " ($it)" },
        "ISB reference frequency" to c.referenceCarrierFreqHzForIsb?.let { f(it / 1e6, 3, " MHz") },
        "ISB reference code" to c.referenceCodeTypeForIsb,
    )

    fun measurementRows(m: GnssMeasurementReading, clock: GnssClockReading): List<Pair<String, String?>> {
        val c = m.constellation
        return listOf(
            "System" to "${c.label} (${m.constellationCode})",
            "SV" to "${m.svid}",
            "Signal" to signalLabel(m),
            "Carrier frequency" to m.carrierFreqHz?.let { f(it / 1e6, 3, " MHz") },
            "Code type" to m.codeType,
            "C/N0" to f(m.cn0DbHz, 1, " dB-Hz"),
            "Baseband C/N0" to f(m.basebandCn0DbHz, 1, " dB-Hz"),
            "SNR" to f(m.snrDb, 1, " dB"),
            "AGC (per signal)" to f(m.agcLevelDb, 1, " dB"),
            "State" to "${GnssRawLabels.state(m.state).joinToString(", ")} (0x${Integer.toHexString(m.state)})",
            "Received SV time" to "${m.receivedSvTimeNs} ns",
            "Received SV time uncertainty" to "${m.receivedSvTimeUncertaintyNs} ns",
            "Time offset" to f(m.timeOffsetNs, 3, " ns"),
            "Pseudorange rate" to f(m.pseudorangeRateMps, 3, " m/s"),
            "Pseudorange rate uncertainty" to f(m.pseudorangeRateUncertaintyMps, 3, " m/s"),
            "Doppler (derived)" to f(GnssRawMath.dopplerHz(m), 1, " Hz"),
            "Pseudorange (derived)" to f(GnssRawMath.pseudorangeM(m, clock)?.div(1000), 3, " km"),
            "ADR state" to "${GnssRawLabels.adrState(m.adrState).joinToString(", ")} (0x${Integer.toHexString(m.adrState)})",
            "Accumulated delta range" to if (m.adrState and GnssRawLabels.ADR_STATE_VALID != 0) f(m.adrM, 3, " m") else null,
            "ADR uncertainty" to if (m.adrState and GnssRawLabels.ADR_STATE_VALID != 0) f(m.adrUncertaintyM, 3, " m") else null,
            "Multipath" to GnssRawLabels.multipath(m.multipathIndicator),
            "Full inter-signal bias" to f(m.fullIsbNs, 3, " ns"),
            "Full ISB uncertainty" to f(m.fullIsbUncertaintyNs, 3, " ns"),
            "Satellite inter-signal bias" to f(m.satelliteIsbNs, 3, " ns"),
            "Satellite ISB uncertainty" to f(m.satelliteIsbUncertaintyNs, 3, " ns"),
        )
    }

    fun capabilityValue(value: Boolean?, sinceApi: Int, code: Int? = null): String = when {
        value == true -> "yes"
        value == false -> "no"
        code == 0 -> "unknown"
        else -> "— (needs Android API $sinceApi)"
    }

    fun antennaRows(a: GnssAntenna): List<Pair<String, String?>> = listOf(
        "Carrier frequency" to f(a.carrierFreqMhz, 3, " MHz"),
        "Phase centre offset X" to "${f(a.pcoXMm, 2)} ± ${f(a.pcoXUncMm, 2)} mm",
        "Phase centre offset Y" to "${f(a.pcoYMm, 2)} ± ${f(a.pcoYUncMm, 2)} mm",
        "Phase centre offset Z" to "${f(a.pcoZMm, 2)} ± ${f(a.pcoZUncMm, 2)} mm",
        "Phase centre variation grid" to a.phaseCenterVariation?.let {
            "${it.rows} × ${it.columns} (Δφ ${f(it.deltaPhiDeg, 1)}°, Δθ ${f(it.deltaThetaDeg, 1)}°)"
        },
        "Signal gain grid" to a.signalGain?.let {
            "${it.rows} × ${it.columns} (Δφ ${f(it.deltaPhiDeg, 1)}°, Δθ ${f(it.deltaThetaDeg, 1)}°)"
        },
    )

    /**
     * Raw-dump text for NMEA (counts, chip fix state, last [nmeaLines] sentences with the position masked) and
     * navigation messages (counts, last [navLines] with hex data and the derived GPS header).
     */
    fun messagesDump(
        nmea: List<NmeaSentence>, nmeaCounts: Map<String, Long>, nmeaTotal: Long, fix: NmeaFixInfo, nowNs: Long,
        nav: List<NavMessageReading>, navCounts: Map<Int, Long>, navTotal: Long, navState: String,
        nmeaLines: Int = 40, navLines: Int = 20,
    ): String = buildString {
        appendLine()
        appendLine("NMEA: $nmeaTotal sentences; " + nmeaCounts.entries.joinToString("  ") { "${it.key}=${it.value}" }.ifEmpty { "none" })
        appendLine(
            "Chip fix state: type=${fix.fixTypeLabel(nowNs) ?: "-"} gsaMode=${fix.gsaMode ?: "-"} pdop=${fix.pdop ?: "-"}" +
                " hdop=${fix.hdop ?: "-"} vdop=${fix.vdop ?: "-"} ggaQuality=${fix.ggaQuality ?: "-"} ggaSats=${fix.ggaSatellites ?: "-"}",
        )
        appendLine("Last ${minOf(nmeaLines, nmea.size)} sentences (position fields hidden; checksums are of the original sentences):")
        nmea.takeLast(nmeaLines).forEach { appendLine("  ${it.elapsedNs} ${Nmea.maskPosition(it.text)}") }
        appendLine("Navigation messages ($navState): $navTotal; " +
            navCounts.entries.joinToString("  ") { "${NavMessageLabels.type(it.key)}=${it.value}" }.ifEmpty { "none" })
        nav.takeLast(navLines).forEach { m ->
            val h = GpsLnav.header(m)?.let { " subframe=${it.subframeId} tow=${it.towSeconds}s(derived) preamble=${it.preambleOk}" } ?: ""
            appendLine(
                "  ${m.elapsedNs} type=0x${Integer.toHexString(m.type)} sv=${m.svid} msg=${m.messageId}/${m.submessageId}" +
                    " status=${m.status}$h data=${NavMessageLabels.hex(m.data)}",
            )
        }
    }

    /** Raw-dump text for one measurement event and the phone info (no position: measurements carry none). */
    fun dump(e: GnssMeasurementEvent?, phone: GnssPhoneInfo?, controller: String = "-"): String = buildString {
        appendLine()
        if (phone != null) {
            appendLine("GNSS hardware: model=${phone.hardwareModel ?: "-"} year=${phone.hardwareYear ?: "-"}")
            appendLine("Capabilities: " + phone.capabilities.joinToString("  ") { "${it.name}=${it.value ?: it.code ?: "-"}" })
            appendLine("Signal types: " + phone.signalTypes.joinToString("  ") {
                "${Constellation.fromCode(it.constellationCode).label} ${f(it.carrierFreqHz / 1e6, 3)} MHz ${it.codeType}"
            }.ifEmpty { "-" })
            appendLine("Antennas: " + (phone.antennas?.joinToString("  ") { a -> antennaRows(a).joinToString(", ") { "${it.first}=${it.second ?: "-"}" } } ?: "-"))
        }
        appendLine("Measurement callback: $controller")
        if (e == null) { appendLine("Raw measurements: none yet (they start a second after the GNSS engine; wait ~5 s before Save)"); return@buildString }
        appendLine("Raw measurements: ${e.measurements.size} signals, elapsedNs=${e.elapsedNs} fullTracking=${e.isFullTracking ?: "-"}")
        appendLine("Clock: " + clockRows(e.clock).joinToString("  ") { "${it.first}=${it.second ?: "-"}" })
        appendLine("AGC: " + e.agcs.joinToString("  ") { "${agcLabel(it)}=${f(it.levelDb, 2)} dB" }.ifEmpty { "-" })
        for (m in e.measurements) {
            appendLine(measurementRows(m, e.clock).joinToString("  ") { "${it.first}=${it.second ?: "-"}" })
        }
        appendLine("Platform toString:")
        appendLine(e.raw)
    }
}
