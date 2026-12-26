package com.rfwalker.core.gnss

import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.model.GnssEngineInfo
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import java.time.Instant
import java.util.Locale

/**
 * Plain-text dump of one GNSS batch with every raw `GnssStatus` value per signal and the fix values. The position
 * (latitude/longitude) is never written: dumps are shared files, and coordinates stay on the GNSS screen (06-gnss.md).
 */
object GnssRawDump {
    private fun f(v: Number?, digits: Int = 1): String =
        v?.let { String.format(Locale.ROOT, "%.${digits}f", it.toDouble()) } ?: "-"

    fun format(wallMs: Long, elapsedNs: Long, items: List<GnssReading>, demo: Boolean, gnssThresholds: Thresholds): String = buildString {
        val sats = items.filterIsInstance<GnssSatReading>()
        val fix = items.filterIsInstance<GnssFixReading>().lastOrNull()
        val engine = items.filterIsInstance<GnssEngineInfo>().lastOrNull()
        val s = GnssSummary.of(sats, fix, elapsedNs)
        appendLine("RF Walker GNSS raw dump")
        appendLine("Wall clock: ${Instant.ofEpochMilli(wallMs)}  (wallMs=$wallMs)")
        appendLine("Elapsed realtime: $elapsedNs ns")
        if (demo) appendLine("DEMO MODE: values below are fake and must not be used as fixtures")
        appendLine(
            "Summary: signals=${s.signalsListed} satsListed=${s.satsListed} visible=${s.satsVisible} used=${s.satsUsed}" +
                " top4=${f(s.top4Cn0DbHz)} dB-Hz (of ${s.top4Count}) max=${f(s.maxCn0DbHz)} dB-Hz" +
                " quality=${GnssQuality.of(s.top4Cn0DbHz, gnssThresholds).label} l5Signals=${s.l5Signals}",
        )
        appendLine(
            "Per constellation (visible/used/listed): " +
                s.perConstellation.entries.sortedBy { it.key.code }
                    .joinToString("  ") { (c, n) -> "${c.label} ${n.visible}/${n.used}/${n.listed}" },
        )
        appendLine(
            "Engine: running=${engine?.engineRunning ?: "-"} ttff=${engine?.ttffMs?.let { "$it ms" } ?: "-"}" +
                " statusCallbacks=${engine?.statusCallbacks ?: "-"}",
        )
        if (fix == null) appendLine("Fix: none since the source started") else {
            appendLine(
                "Fix: provider=${fix.provider ?: "-"} position=hidden age=${f(s.fixAgeNs?.div(1e9))} s" +
                    " fresh=${s.hasFix} time=${Instant.ofEpochMilli(fix.fixTimeMs)} elapsedNs=${fix.fixElapsedNs}",
            )
            appendLine(
                "  accuracy=${f(fix.horizontalAccuracyM)} m altitude=${f(fix.altitudeM)} m vAcc=${f(fix.verticalAccuracyM)} m" +
                    " msl=${f(fix.mslAltitudeM)} m mslAcc=${f(fix.mslAltitudeAccuracyM)} m",
            )
            appendLine(
                "  speed=${f(fix.speedMps, 2)} m/s speedAcc=${f(fix.speedAccuracyMps, 2)} m/s" +
                    " bearing=${f(fix.bearingDeg)} deg bearingAcc=${f(fix.bearingAccuracyDeg)} deg" +
                    " elapsedUncertainty=${f(fix.elapsedUncertaintyNs, 0)} ns extrasSatellites=${fix.extrasSatellites ?: "-"}" +
                    " mock=${fix.isMock ?: "-"}",
            )
        }
        appendLine()
        appendLine("constellation(code) svid  cn0  baseband  carrierMHz signal band  elev  azim  used alm eph")
        for (sat in sats) {
            val c = sat.constellation
            appendLine(
                String.format(
                    Locale.ROOT, "%-13s(%d) %4d %5s %8s %11s %-6s %-10s %5s %5s %-4s %-3s %-3s",
                    c.label, sat.constellationCode, sat.svid, f(sat.cn0DbHz?.value), f(sat.basebandCn0DbHz),
                    f(sat.carrierFreqHz?.div(1e6), 3), GnssBands.signalName(c, sat.carrierFreqHz) ?: "-",
                    GnssBands.of(sat.carrierFreqHz).label, f(sat.elevationDeg), f(sat.azimuthDeg),
                    if (sat.usedInFix) "yes" else "no", if (sat.hasAlmanac) "yes" else "no", if (sat.hasEphemeris) "yes" else "no",
                ),
            )
        }
    }
}
