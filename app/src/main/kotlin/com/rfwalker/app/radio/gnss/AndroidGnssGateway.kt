package com.rfwalker.app.radio.gnss

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.units.DbHz
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Public `LocationManager` API only (06-gnss.md). Callbacks run on the main executor; the work per call is small. */
@Singleton
class AndroidGnssGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : GnssGateway {
    private val lm: LocationManager? get() = context.getSystemService(LocationManager::class.java)

    override fun missingPermissions(): List<String> =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    override fun isLocationEnabled(): Boolean = lm?.isLocationEnabled == true

    override fun hasGps(): Boolean =
        lm?.allProviders?.contains(LocationManager.GPS_PROVIDER) == true ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)

    @SuppressLint("MissingPermission") // the source checks missingPermissions() first; SecurityException is caught
    override fun start(listener: GnssListener): AutoCloseable {
        val manager = lm ?: throw IllegalStateException("No LocationManager")
        val executor = context.mainExecutor
        val status = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) = listener.onSatellites(toSats(status))
            override fun onStarted() = listener.onEngine(true)
            override fun onStopped() = listener.onEngine(false)
            override fun onFirstFix(ttffMillis: Int) = listener.onFirstFix(ttffMillis)
        }
        val location = LocationListener { listener.onFix(toFix(it)) }
        manager.registerGnssStatusCallback(executor, status)
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, executor, location)
        } catch (e: RuntimeException) {
            manager.unregisterGnssStatusCallback(status)
            throw e
        }
        return AutoCloseable {
            runCatching { manager.removeUpdates(location) }
            runCatching { manager.unregisterGnssStatusCallback(status) }
        }
    }

    private fun toSats(s: GnssStatus): List<GnssSatReading> = (0 until s.satelliteCount).map { i ->
        val code = s.getConstellationType(i)
        val cn0 = s.getCn0DbHz(i).toDouble()
        GnssSatReading(
            svid = s.getSvid(i),
            constellation = Constellation.fromCode(code),
            cn0DbHz = if (cn0.isFinite() && cn0 >= 0) DbHz(cn0) else null,
            usedInFix = s.usedInFix(i),
            elevationDeg = s.getElevationDegrees(i),
            azimuthDeg = s.getAzimuthDegrees(i),
            carrierFreqHz = if (s.hasCarrierFrequencyHz(i)) s.getCarrierFrequencyHz(i).toDouble() else null,
            basebandCn0DbHz = if (s.hasBasebandCn0DbHz(i)) s.getBasebandCn0DbHz(i).toDouble() else null,
            hasAlmanac = s.hasAlmanacData(i),
            hasEphemeris = s.hasEphemerisData(i),
            constellationCode = code,
        )
    }

    private fun toFix(l: Location): GnssFixReading = GnssFixReading(
        provider = l.provider,
        latitudeDeg = l.latitude,
        longitudeDeg = l.longitude,
        fixTimeMs = l.time,
        fixElapsedNs = l.elapsedRealtimeNanos,
        horizontalAccuracyM = if (l.hasAccuracy()) l.accuracy else null,
        altitudeM = if (l.hasAltitude()) l.altitude else null,
        verticalAccuracyM = if (l.hasVerticalAccuracy()) l.verticalAccuracyMeters else null,
        mslAltitudeM = if (Build.VERSION.SDK_INT >= 34 && l.hasMslAltitude()) l.mslAltitudeMeters else null,
        mslAltitudeAccuracyM =
            if (Build.VERSION.SDK_INT >= 34 && l.hasMslAltitudeAccuracy()) l.mslAltitudeAccuracyMeters else null,
        speedMps = if (l.hasSpeed()) l.speed else null,
        speedAccuracyMps = if (l.hasSpeedAccuracy()) l.speedAccuracyMetersPerSecond else null,
        bearingDeg = if (l.hasBearing()) l.bearing else null,
        bearingAccuracyDeg = if (l.hasBearingAccuracy()) l.bearingAccuracyDegrees else null,
        elapsedUncertaintyNs = if (l.hasElapsedRealtimeUncertaintyNanos()) l.elapsedRealtimeUncertaintyNanos else null,
        extrasSatellites = l.extras?.takeIf { it.containsKey("satellites") }?.getInt("satellites"),
        isMock = if (Build.VERSION.SDK_INT >= 31) l.isMock else null,
    )
}
