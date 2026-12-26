package com.rfwalker.core.model

import com.rfwalker.core.source.Reading
import com.rfwalker.core.units.DbHz

/**
 * Everything the GNSS source emits. One batch is self-contained: every satellite signal of the latest
 * `GnssStatus` ([GnssSatReading]), then the latest location fix ([GnssFixReading], if the engine produced one
 * since the source started) and one [GnssEngineInfo].
 */
sealed interface GnssReading : Reading

/** `GnssStatus.CONSTELLATION_*` codes, kept next to the raw code so an unknown future code is still visible. */
enum class Constellation(val code: Int, val label: String) {
    UNKNOWN(0, "Unknown"),
    GPS(1, "GPS"),
    SBAS(2, "SBAS"),
    GLONASS(3, "GLONASS"),
    QZSS(4, "QZSS"),
    BEIDOU(5, "BeiDou"),
    GALILEO(6, "Galileo"),
    IRNSS(7, "NavIC"),
    ;

    companion object {
        fun fromCode(code: Int): Constellation = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/**
 * One satellite signal from one `GnssStatus` callback, raw platform values. A dual-frequency phone lists the same
 * satellite twice (once per carrier frequency). [constellationCode] is the raw `getConstellationType`.
 * [basebandCn0DbHz] is null unless `hasBasebandCn0DbHz` (API 30). [carrierFreqHz] is null unless
 * `hasCarrierFrequencyHz`. Band labels are derived (`GnssBands`), never stored.
 */
data class GnssSatReading(
    val svid: Int,
    val constellation: Constellation,
    val cn0DbHz: DbHz?,
    val usedInFix: Boolean,
    val elevationDeg: Float?,
    val azimuthDeg: Float?,
    val carrierFreqHz: Double? = null,
    val basebandCn0DbHz: Double? = null,
    val hasAlmanac: Boolean = false,
    val hasEphemeris: Boolean = false,
    val constellationCode: Int = constellation.code,
) : GnssReading

/**
 * The latest location fix from the GPS provider, raw `Location` values; null when the platform says it has none
 * (`hasAccuracy()` false and so on). Coordinates are shown on the GNSS screen only and never written to dumps or
 * survey data. [fixTimeMs] is `getTime()` (UTC), [fixElapsedNs] `getElapsedRealtimeNanos()`.
 */
data class GnssFixReading(
    val provider: String?,
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val fixTimeMs: Long,
    val fixElapsedNs: Long,
    val horizontalAccuracyM: Float? = null,
    val altitudeM: Double? = null,
    val verticalAccuracyM: Float? = null,
    /** Height above mean sea level (API 34). */
    val mslAltitudeM: Double? = null,
    val mslAltitudeAccuracyM: Float? = null,
    val speedMps: Float? = null,
    val speedAccuracyMps: Float? = null,
    val bearingDeg: Float? = null,
    val bearingAccuracyDeg: Float? = null,
    val elapsedUncertaintyNs: Double? = null,
    /** The provider's "satellites" extra, when it sets one. */
    val extrasSatellites: Int? = null,
    /** `isMock()` (API 31); null below. */
    val isMock: Boolean? = null,
) : GnssReading

/**
 * Engine state from `GnssStatus.Callback`: [engineRunning] from onStarted/onStopped (null before either arrived),
 * [ttffMs] from onFirstFix (time to first fix of this session, null before it). [statusCallbacks] counts
 * `onSatelliteStatusChanged` calls since the source started.
 */
data class GnssEngineInfo(
    val engineRunning: Boolean?,
    val ttffMs: Int?,
    val statusCallbacks: Long,
) : GnssReading
