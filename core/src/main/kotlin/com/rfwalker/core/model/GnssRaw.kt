package com.rfwalker.core.model

import com.rfwalker.core.source.Reading

/**
 * Raw GNSS measurements (`GnssMeasurementsEvent`), as the platform gives them. Optional values are null when the
 * matching `has*()` is false or the API level is too low. State and ADR state stay raw ints; labels, pseudorange and
 * Doppler are derived in `GnssRawLabels` / `GnssRawMath` and never stored.
 */
data class GnssMeasurementEvent(
    val elapsedNs: Long,
    val wallMs: Long,
    val clock: GnssClockReading,
    val measurements: List<GnssMeasurementReading>,
    /** `getGnssAutomaticGainControls()` (API 33); empty below or when the chip reports none. */
    val agcs: List<GnssAgcReading> = emptyList(),
    /** `isFullTracking()` when `hasIsFullTracking()` (API 34); null otherwise. */
    val isFullTracking: Boolean? = null,
    /** Platform `toString()` of the event, capped, for the raw dump only. */
    val raw: String = "",
) : Reading

/** Every `GnssClock` getter. `timeNanos` and the discontinuity count are always present. */
data class GnssClockReading(
    val timeNanos: Long,
    val hardwareClockDiscontinuityCount: Int,
    val timeUncertaintyNs: Double? = null,
    val fullBiasNanos: Long? = null,
    val biasNs: Double? = null,
    val biasUncertaintyNs: Double? = null,
    val driftNsPerS: Double? = null,
    val driftUncertaintyNsPerS: Double? = null,
    val leapSecond: Int? = null,
    val elapsedRealtimeNs: Long? = null,
    val elapsedRealtimeUncertaintyNs: Double? = null,
    /** Inter-signal-bias reference (API 30). */
    val referenceConstellationForIsb: Int? = null,
    val referenceCarrierFreqHzForIsb: Double? = null,
    val referenceCodeTypeForIsb: String? = null,
)

/**
 * One signal of one satellite. [carrierFreqHz] null unless `hasCarrierFrequencyHz`. [agcLevelDb] is the per-signal
 * AGC (deprecated in API 33 in favour of [GnssMeasurementEvent.agcs], still read when the chip fills it).
 */
data class GnssMeasurementReading(
    val svid: Int,
    val constellationCode: Int,
    val timeOffsetNs: Double,
    val state: Int,
    val receivedSvTimeNs: Long,
    val receivedSvTimeUncertaintyNs: Long,
    val cn0DbHz: Double,
    val pseudorangeRateMps: Double,
    val pseudorangeRateUncertaintyMps: Double,
    val adrState: Int,
    val adrM: Double,
    val adrUncertaintyM: Double,
    val multipathIndicator: Int,
    val carrierFreqHz: Double? = null,
    val basebandCn0DbHz: Double? = null,
    val snrDb: Double? = null,
    val agcLevelDb: Double? = null,
    val codeType: String? = null,
    val fullIsbNs: Double? = null,
    val fullIsbUncertaintyNs: Double? = null,
    val satelliteIsbNs: Double? = null,
    val satelliteIsbUncertaintyNs: Double? = null,
) {
    val constellation: Constellation get() = Constellation.fromCode(constellationCode)
}

/** One entry of `GnssMeasurementsEvent.getGnssAutomaticGainControls()` (API 33). */
data class GnssAgcReading(val constellationCode: Int, val carrierFreqHz: Long, val levelDb: Double)

/**
 * This phone's GNSS hardware: `getGnssHardwareModelName`, `getGnssYearOfHardware` (0 = unknown → null),
 * `GnssCapabilities` rows, signal types (API 34) and antenna info (API 31).
 */
data class GnssPhoneInfo(
    val hardwareModel: String?,
    val hardwareYear: Int?,
    val capabilities: List<GnssCapabilityRow>,
    val signalTypes: List<GnssSignalTypeInfo>,
    /** Null when the API level is too low or the chip gave no list; empty when it gave an empty one. */
    val antennas: List<GnssAntenna>?,
)

/**
 * One `GnssCapabilities.has*()` value. [value] is null when the phone's API level is below [sinceApi].
 * `hasAccumulatedDeltaRange` is a tri-state int (0 unknown / 1 supported / 2 unsupported) kept in [code].
 */
data class GnssCapabilityRow(val name: String, val sinceApi: Int, val value: Boolean?, val code: Int? = null)

data class GnssSignalTypeInfo(val constellationCode: Int, val carrierFreqHz: Double, val codeType: String)

/** `GnssAntennaInfo`: phase-centre offset and the correction grids (raw arrays, degrees per step). */
data class GnssAntenna(
    val carrierFreqMhz: Double,
    val pcoXMm: Double, val pcoXUncMm: Double,
    val pcoYMm: Double, val pcoYUncMm: Double,
    val pcoZMm: Double, val pcoZUncMm: Double,
    val phaseCenterVariation: GnssSphericalGrid?,
    val signalGain: GnssSphericalGrid?,
)

data class GnssSphericalGrid(
    val deltaPhiDeg: Double,
    val deltaThetaDeg: Double,
    val values: List<List<Double>>,
    val uncertainties: List<List<Double>>,
) {
    val rows: Int get() = values.size
    val columns: Int get() = values.firstOrNull()?.size ?: 0
}
