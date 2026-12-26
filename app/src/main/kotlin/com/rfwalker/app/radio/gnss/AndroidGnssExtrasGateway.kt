package com.rfwalker.app.radio.gnss

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssAntennaInfo
import android.location.GnssCapabilities
import android.location.GnssClock
import android.location.GnssMeasurement
import android.location.GnssMeasurementRequest
import android.location.GnssMeasurementsEvent
import android.location.GnssNavigationMessage
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import com.rfwalker.core.model.NavMessageReading
import com.rfwalker.core.model.NmeaSentence
import android.os.Build
import android.os.SystemClock
import androidx.annotation.ChecksSdkIntAtLeast
import com.rfwalker.core.model.GnssAgcReading
import com.rfwalker.core.model.GnssAntenna
import com.rfwalker.core.model.GnssCapabilityRow
import com.rfwalker.core.model.GnssClockReading
import com.rfwalker.core.model.GnssMeasurementEvent
import com.rfwalker.core.model.GnssMeasurementReading
import com.rfwalker.core.model.GnssPhoneInfo
import com.rfwalker.core.model.GnssSignalTypeInfo
import com.rfwalker.core.model.GnssSphericalGrid
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Public `LocationManager` GNSS extras only. API levels checked in api-versions.xml (android-36). */
@Singleton
class AndroidGnssExtrasGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : GnssExtrasGateway {
    private val lm: LocationManager? get() = context.getSystemService(LocationManager::class.java)

    @SuppressLint("MissingPermission") // the screen holds the GNSS source, which checks permission; SecurityException is caught
    override fun startMeasurements(fullTracking: Boolean, onEvent: (GnssMeasurementEvent) -> Unit): AutoCloseable? {
        val manager = lm ?: return null
        val cb = object : GnssMeasurementsEvent.Callback() {
            override fun onGnssMeasurementsReceived(event: GnssMeasurementsEvent) {
                onEvent(toEvent(event))
            }
        }
        val ok = if (Build.VERSION.SDK_INT >= 31) {
            val request = GnssMeasurementRequest.Builder().setFullTracking(fullTracking).build()
            manager.registerGnssMeasurementsCallback(request, context.mainExecutor, cb)
        } else {
            manager.registerGnssMeasurementsCallback(context.mainExecutor, cb)
        }
        if (!ok) return null
        return AutoCloseable { runCatching { manager.unregisterGnssMeasurementsCallback(cb) } }
    }

    override fun phoneInfo(): GnssPhoneInfo {
        val manager = lm
        val caps = manager?.gnssCapabilities
        return GnssPhoneInfo(
            hardwareModel = runCatching { manager?.gnssHardwareModelName }.getOrNull()?.takeIf { it.isNotBlank() },
            hardwareYear = runCatching { manager?.gnssYearOfHardware }.getOrNull()?.takeIf { it > 0 },
            capabilities = caps?.let { capabilityRows(it) }.orEmpty(),
            signalTypes = if (Build.VERSION.SDK_INT >= 34 && caps != null) {
                runCatching {
                    caps.gnssSignalTypes.map { GnssSignalTypeInfo(it.constellationType, it.carrierFrequencyHz, it.codeType) }
                }.getOrDefault(emptyList())
            } else emptyList(),
            antennas = if (Build.VERSION.SDK_INT >= 31) {
                runCatching { manager?.gnssAntennaInfos?.map(::toAntenna) }.getOrNull()
            } else null,
        )
    }

    override fun startAntennaInfo(onAntennas: (List<GnssAntenna>) -> Unit): AutoCloseable? {
        val manager = lm ?: return null
        val listener = GnssAntennaInfo.Listener { list -> onAntennas(list.map(::toAntenna)) }
        val ok = runCatching { manager.registerAntennaInfoListener(context.mainExecutor, listener) }.getOrDefault(false)
        if (!ok) return null
        return AutoCloseable { runCatching { manager.unregisterAntennaInfoListener(listener) } }
    }

    @SuppressLint("MissingPermission") // SecurityException is caught by the controller
    override fun startNmea(onSentence: (NmeaSentence) -> Unit): AutoCloseable? {
        val manager = lm ?: return null
        val listener = OnNmeaMessageListener { message, timestamp ->
            onSentence(NmeaSentence(SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis(), timestamp, message))
        }
        if (!manager.addNmeaListener(context.mainExecutor, listener)) return null
        return AutoCloseable { runCatching { manager.removeNmeaListener(listener) } }
    }

    @SuppressLint("MissingPermission") // SecurityException is caught by the controller
    override fun startNavMessages(onMessage: (NavMessageReading) -> Unit): AutoCloseable? {
        val manager = lm ?: return null
        val cb = object : GnssNavigationMessage.Callback() {
            override fun onGnssNavigationMessageReceived(m: GnssNavigationMessage) {
                onMessage(
                    NavMessageReading(
                        SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis(), m.type, m.svid, m.messageId,
                        m.submessageId, m.status, m.data ?: ByteArray(0),
                    ),
                )
            }
        }
        if (!manager.registerGnssNavigationMessageCallback(context.mainExecutor, cb)) return null
        return AutoCloseable { runCatching { manager.unregisterGnssNavigationMessageCallback(cb) } }
    }

    // ---- mapping ----

    /** [get] runs only from API [since]; Lint reads the annotation (docs/02-architecture.md "API level rule"). */
    @ChecksSdkIntAtLeast(parameter = 1, lambda = 2)
    private inline fun row(name: String, since: Int, get: () -> Boolean) =
        GnssCapabilityRow(name, since, if (Build.VERSION.SDK_INT >= since) runCatching(get).getOrNull() else null)

    private fun capabilityRows(c: GnssCapabilities): List<GnssCapabilityRow> {
        val rows = mutableListOf<GnssCapabilityRow>()
        rows += row("Raw measurements", 31) { c.hasMeasurements() }
        rows += row("Navigation messages", 31) { c.hasNavigationMessages() }
        rows += if (Build.VERSION.SDK_INT >= 31) row("Antenna info", 31) { c.hasAntennaInfo() } else row("Antenna info", 30) { legacyAntenna(c) }
        val adr = if (Build.VERSION.SDK_INT >= 34) runCatching { c.hasAccumulatedDeltaRange() }.getOrNull() else null
        rows += GnssCapabilityRow("Accumulated delta range", 34, adr?.let { it == 1 }?.takeIf { adr != 0 }, code = adr)
        if (Build.VERSION.SDK_INT >= 34) {
            rows += row("Satellite PVT", 34) { c.hasSatellitePvt() }
            rows += row("Correlation vectors", 34) { c.hasMeasurementCorrelationVectors() }
            rows += row("Measurement corrections", 34) { c.hasMeasurementCorrections() }
            rows += row("Corrections: line-of-sight sats", 34) { c.hasMeasurementCorrectionsLosSats() }
            rows += row("Corrections: excess path length", 34) { c.hasMeasurementCorrectionsExcessPathLength() }
            rows += row("Corrections: reflecting plane", 34) { c.hasMeasurementCorrectionsReflectingPlane() }
            rows += row("Corrections for driving", 34) { c.hasMeasurementCorrectionsForDriving() }
            rows += row("Satellite blocklist", 34) { c.hasSatelliteBlocklist() }
            rows += row("Geofencing", 34) { c.hasGeofencing() }
            rows += row("Low power mode", 34) { c.hasLowPowerMode() }
            rows += row("MS-assisted (MSA)", 34) { c.hasMsa() }
            rows += row("MS-based (MSB)", 34) { c.hasMsb() }
            rows += row("On-demand time", 34) { c.hasOnDemandTime() }
            rows += row("Scheduling", 34) { c.hasScheduling() }
            rows += row("Single-shot fix", 34) { c.hasSingleShotFix() }
            rows += row("Power: total", 34) { c.hasPowerTotal() }
            rows += row("Power: single-band tracking", 34) { c.hasPowerSinglebandTracking() }
            rows += row("Power: multi-band tracking", 34) { c.hasPowerMultibandTracking() }
            rows += row("Power: single-band acquisition", 34) { c.hasPowerSinglebandAcquisition() }
            rows += row("Power: multi-band acquisition", 34) { c.hasPowerMultibandAcquisition() }
            rows += row("Power: other modes", 34) { c.hasPowerOtherModes() }
        } else {
            for (n in API34_NAMES) rows += GnssCapabilityRow(n, 34, null)
        }
        return rows
    }

    @Suppress("DEPRECATION")
    private fun legacyAntenna(c: GnssCapabilities) = c.hasGnssAntennaInfo()

    private fun toAntenna(a: GnssAntennaInfo): GnssAntenna {
        val p = a.phaseCenterOffset
        return GnssAntenna(
            carrierFreqMhz = a.carrierFrequencyMHz,
            pcoXMm = p.xOffsetMm, pcoXUncMm = p.xOffsetUncertaintyMm,
            pcoYMm = p.yOffsetMm, pcoYUncMm = p.yOffsetUncertaintyMm,
            pcoZMm = p.zOffsetMm, pcoZUncMm = p.zOffsetUncertaintyMm,
            phaseCenterVariation = a.phaseCenterVariationCorrections?.let(::toGrid),
            signalGain = a.signalGainCorrections?.let(::toGrid),
        )
    }

    private fun toGrid(s: GnssAntennaInfo.SphericalCorrections) = GnssSphericalGrid(
        deltaPhiDeg = s.deltaPhi, deltaThetaDeg = s.deltaTheta,
        values = s.correctionsArray.map { it.toList() },
        uncertainties = s.correctionUncertaintiesArray.map { it.toList() },
    )

    private fun toEvent(e: GnssMeasurementsEvent): GnssMeasurementEvent = GnssMeasurementEvent(
        elapsedNs = SystemClock.elapsedRealtimeNanos(),
        wallMs = System.currentTimeMillis(),
        clock = toClock(e.clock),
        measurements = e.measurements.map(::toMeasurement),
        agcs = if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                e.gnssAutomaticGainControls.map { GnssAgcReading(it.constellationType, it.carrierFrequencyHz, it.levelDb) }
            }.getOrDefault(emptyList())
        } else emptyList(),
        isFullTracking = if (Build.VERSION.SDK_INT >= 34 && e.hasIsFullTracking()) e.isFullTracking else null,
        raw = e.toString().take(RAW_CAP),
    )

    private fun toClock(c: GnssClock) = GnssClockReading(
        timeNanos = c.timeNanos,
        hardwareClockDiscontinuityCount = c.hardwareClockDiscontinuityCount,
        timeUncertaintyNs = if (c.hasTimeUncertaintyNanos()) c.timeUncertaintyNanos else null,
        fullBiasNanos = if (c.hasFullBiasNanos()) c.fullBiasNanos else null,
        biasNs = if (c.hasBiasNanos()) c.biasNanos else null,
        biasUncertaintyNs = if (c.hasBiasUncertaintyNanos()) c.biasUncertaintyNanos else null,
        driftNsPerS = if (c.hasDriftNanosPerSecond()) c.driftNanosPerSecond else null,
        driftUncertaintyNsPerS = if (c.hasDriftUncertaintyNanosPerSecond()) c.driftUncertaintyNanosPerSecond else null,
        leapSecond = if (c.hasLeapSecond()) c.leapSecond else null,
        elapsedRealtimeNs = if (c.hasElapsedRealtimeNanos()) c.elapsedRealtimeNanos else null,
        elapsedRealtimeUncertaintyNs = if (c.hasElapsedRealtimeUncertaintyNanos()) c.elapsedRealtimeUncertaintyNanos else null,
        referenceConstellationForIsb = if (c.hasReferenceConstellationTypeForIsb()) c.referenceConstellationTypeForIsb else null,
        referenceCarrierFreqHzForIsb = if (c.hasReferenceCarrierFrequencyHzForIsb()) c.referenceCarrierFrequencyHzForIsb else null,
        referenceCodeTypeForIsb = if (c.hasReferenceCodeTypeForIsb()) c.referenceCodeTypeForIsb else null,
    )

    @Suppress("DEPRECATION") // per-signal AGC: deprecated in 33, still read when the chip fills it
    private fun toMeasurement(m: GnssMeasurement) = GnssMeasurementReading(
        svid = m.svid,
        constellationCode = m.constellationType,
        timeOffsetNs = m.timeOffsetNanos,
        state = m.state,
        receivedSvTimeNs = m.receivedSvTimeNanos,
        receivedSvTimeUncertaintyNs = m.receivedSvTimeUncertaintyNanos,
        cn0DbHz = m.cn0DbHz,
        pseudorangeRateMps = m.pseudorangeRateMetersPerSecond,
        pseudorangeRateUncertaintyMps = m.pseudorangeRateUncertaintyMetersPerSecond,
        adrState = m.accumulatedDeltaRangeState,
        adrM = m.accumulatedDeltaRangeMeters,
        adrUncertaintyM = m.accumulatedDeltaRangeUncertaintyMeters,
        multipathIndicator = m.multipathIndicator,
        carrierFreqHz = if (m.hasCarrierFrequencyHz()) m.carrierFrequencyHz.toDouble() else null,
        basebandCn0DbHz = if (m.hasBasebandCn0DbHz()) m.basebandCn0DbHz else null,
        snrDb = if (m.hasSnrInDb()) m.snrInDb else null,
        agcLevelDb = if (m.hasAutomaticGainControlLevelDb()) m.automaticGainControlLevelDb else null,
        codeType = if (m.hasCodeType()) m.codeType else null,
        fullIsbNs = if (m.hasFullInterSignalBiasNanos()) m.fullInterSignalBiasNanos else null,
        fullIsbUncertaintyNs = if (m.hasFullInterSignalBiasUncertaintyNanos()) m.fullInterSignalBiasUncertaintyNanos else null,
        satelliteIsbNs = if (m.hasSatelliteInterSignalBiasNanos()) m.satelliteInterSignalBiasNanos else null,
        satelliteIsbUncertaintyNs =
            if (m.hasSatelliteInterSignalBiasUncertaintyNanos()) m.satelliteInterSignalBiasUncertaintyNanos else null,
    )

    companion object {
        private const val RAW_CAP = 20_000
        private val API34_NAMES = listOf(
            "Satellite PVT", "Correlation vectors", "Measurement corrections", "Corrections: line-of-sight sats",
            "Corrections: excess path length", "Corrections: reflecting plane", "Corrections for driving",
            "Satellite blocklist", "Geofencing", "Low power mode", "MS-assisted (MSA)", "MS-based (MSB)",
            "On-demand time", "Scheduling", "Single-shot fix", "Power: total", "Power: single-band tracking",
            "Power: multi-band tracking", "Power: single-band acquisition", "Power: multi-band acquisition",
            "Power: other modes",
        )
    }
}
