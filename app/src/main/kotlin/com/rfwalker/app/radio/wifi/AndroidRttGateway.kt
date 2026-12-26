package com.rfwalker.app.radio.wifi

import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.rfwalker.app.permissions.Feature
import com.rfwalker.core.ble.AdParser
import com.rfwalker.core.model.RttResult
import com.rfwalker.core.wifi.RttStats
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Public SDK only: `WifiRttManager.startRanging` to APs from the platform's current scan list. */
@Singleton
class AndroidRttGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : RttGateway {
    private val hasFeature = context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)
    private val rtt: WifiRttManager? =
        if (hasFeature) context.getSystemService(WifiRttManager::class.java) else null
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    override fun isAvailable(): Boolean = runCatching { rtt?.isAvailable == true }.getOrDefault(false)

    override fun maxPeers(): Int = RangingRequest.getMaxPeers()

    override suspend fun range(bssids: List<String>): RttOutcome {
        val mgr = rtt ?: return RttOutcome.Failed("This phone has no Wi-Fi RTT")
        val missing = Feature.WIFI.permissions().filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) return RttOutcome.Failed("Permission missing: ${missing.joinToString { it.substringAfterLast('.') }}")
        val scan = withContext(Dispatchers.IO) {
            try {
                wifi.scanResults.orEmpty()
            } catch (e: SecurityException) {
                null
            }
        } ?: return RttOutcome.Failed("Scan list not readable")
        val wanted = bssids.map { it.lowercase() }.toSet()
        val aps = scan.filter { it.BSSID?.lowercase() in wanted }
        if (aps.isEmpty()) return RttOutcome.Failed("Those APs are no longer in the scan list")
        val request = try {
            RangingRequest.Builder().apply { aps.forEach { addAccessPoint(it) } }.build()
        } catch (e: IllegalArgumentException) {
            return RttOutcome.Failed("Request refused: ${e.message}")
        }
        return suspendCancellableCoroutine { cont ->
            try {
                mgr.startRanging(request, { it.run() }, object : RangingResultCallback() {
                    override fun onRangingFailure(code: Int) {
                        if (cont.isActive) cont.resume(RttOutcome.Failed("Ranging failed: ${RttStats.failureLabel(code)} (code $code)"))
                    }

                    override fun onRangingResults(results: List<RangingResult>) {
                        if (cont.isActive) cont.resume(RttOutcome.Results(results.map { it.toRtt() }))
                    }
                })
            } catch (e: SecurityException) {
                cont.resume(RttOutcome.Failed("Permission refused by the platform"))
            } catch (e: IllegalStateException) {
                cont.resume(RttOutcome.Failed("Wi-Fi RTT is not available now"))
            }
        }
    }

    private fun RangingResult.toRtt(): RttResult {
        val ok = status == RangingResult.STATUS_SUCCESS
        // The measured getters throw unless the status is success.
        fun <T> m(f: () -> T): T? = if (ok) runCatching(f).getOrNull() else null
        val v = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        return RttResult(
            bssid = macAddress?.toString().orEmpty(),
            status = status,
            distanceMm = m { distanceMm },
            distanceStdDevMm = m { distanceStdDevMm },
            rssiDbm = m { rssi },
            attempted = m { numAttemptedMeasurements },
            successful = m { numSuccessfulMeasurements },
            elapsedNs = SystemClock.elapsedRealtimeNanos(),
            wallClockMs = System.currentTimeMillis(),
            is80211az = if (v) m { is80211azNtbMeasurement } else null,
            rangingTimestampMs = m { rangingTimestampMillis }?.takeIf { it > 0 },
            is80211mc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) m { is80211mcMeasurement } else null,
            freqMhz = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                m { measurementChannelFrequencyMHz }?.takeIf { it != RangingResult.UNSPECIFIED }
            } else null,
            bandwidthCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                m { measurementBandwidth }?.takeIf { it != RangingResult.UNSPECIFIED }
            } else null,
            lciHex = if (v) m { lci }?.takeIf { it.isNotEmpty() }?.let(AdParser::hex) else null,
            lcrHex = if (v) m { lcr }?.takeIf { it.isNotEmpty() }?.let(AdParser::hex) else null,
        )
    }
}
