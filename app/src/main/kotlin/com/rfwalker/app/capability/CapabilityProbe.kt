package com.rfwalker.app.capability

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.TelephonyManager
import androidx.annotation.ChecksSdkIntAtLeast
import com.rfwalker.core.capability.Area
import com.rfwalker.core.capability.CapabilityReport
import com.rfwalker.core.capability.ProbeAnswers
import com.rfwalker.core.capability.ProbeKeys as K
import com.rfwalker.core.capability.ProbeValue
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Runs the public-API capability check once. [run] reports each [Area] as it finishes. */
interface CapabilityProbe {
    suspend fun run(onArea: (Area) -> Unit): ProbeAnswers
}

/**
 * Collects answers raw. Below the API level, a permission problem, or Bluetooth off (the PHY / extended getters return
 * false while the adapter is off) all become [ProbeValue.NotCheckable], so the rules never cut on them.
 */
class ProbeAnswersBuilder(private val sdk: Int, private val bluetoothOn: Boolean) {
    val answers: MutableMap<String, ProbeValue> = linkedMapOf()

    private fun put(key: String, minSdk: Int, f: () -> ProbeValue?) {
        answers[key] = when {
            sdk < minSdk -> ProbeValue.NotCheckable("needs Android API $minSdk")
            !bluetoothOn && key.startsWith("BluetoothAdapter.") && key != K.BT_ADAPTER_STATE ->
                ProbeValue.NotCheckable(CapabilityReport.BLUETOOTH_OFF)
            else -> try {
                f() ?: ProbeValue.NotCheckable("no answer")
            } catch (e: SecurityException) {
                ProbeValue.NotCheckable("needs a permission the app does not have")
            } catch (e: Throwable) {
                ProbeValue.Threw("${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    // The lambda runs only when sdk >= minSdk. In the app, sdk is Build.VERSION.SDK_INT (JVM tests pass other values),
    // so the annotation tells Lint the truth (docs/02-architecture.md "API level rule").
    @ChecksSdkIntAtLeast(parameter = 1, lambda = 2)
    fun bool(key: String, minSdk: Int, f: () -> Boolean?) = put(key, minSdk) { f()?.let { ProbeValue.Bool(it) } }
    @ChecksSdkIntAtLeast(parameter = 1, lambda = 2)
    fun num(key: String, minSdk: Int, f: () -> Number?) = put(key, minSdk) { f()?.let { ProbeValue.Num(it.toLong()) } }
    @ChecksSdkIntAtLeast(parameter = 1, lambda = 2)
    fun text(key: String, minSdk: Int, f: () -> String?) = put(key, minSdk) { f()?.let { ProbeValue.Text(it) } }
}

/** API levels checked in api-versions.xml (android-36), 2026-12-02. */
@Singleton
class AndroidCapabilityProbe @Inject constructor(@ApplicationContext private val context: Context) : CapabilityProbe {
    override suspend fun run(onArea: (Area) -> Unit): ProbeAnswers = withContext(Dispatchers.Default) {
        val sdk = Build.VERSION.SDK_INT
        val pm = context.packageManager
        val adapter: BluetoothAdapter? = runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter }.getOrNull()
        val btOn = runCatching { adapter?.state == BluetoothAdapter.STATE_ON }.getOrDefault(false)
        val b = ProbeAnswersBuilder(sdk, btOn)
        fun feature(key: String, name: String, minSdk: Int = 1) = b.bool(key, minSdk) { pm.hasSystemFeature(name) }

        b.num(K.SDK, 1) { sdk }
        // Cellular
        val tm = context.getSystemService(TelephonyManager::class.java)
        feature(K.PM_TELEPHONY, PackageManager.FEATURE_TELEPHONY)
        feature(K.PM_TELEPHONY_RADIO_ACCESS, "android.hardware.telephony.radio.access", 33)
        b.num(K.TM_SUPPORTED_MODEMS, 30) { tm?.supportedModemCount }
        b.num(K.TM_ACTIVE_MODEMS, 30) { tm?.activeModemCount }
        onArea(Area.CELLULAR)
        // Wi-Fi
        val wm = context.getSystemService(WifiManager::class.java)
        feature(K.PM_WIFI, PackageManager.FEATURE_WIFI)
        feature(K.PM_WIFI_RTT, PackageManager.FEATURE_WIFI_RTT)
        feature(K.PM_WIFI_DIRECT, PackageManager.FEATURE_WIFI_DIRECT)
        feature(K.PM_WIFI_AWARE, PackageManager.FEATURE_WIFI_AWARE)
        b.bool(K.WM_5GHZ, 21) { wm?.is5GHzBandSupported }
        b.bool(K.WM_6GHZ, 30) { wm?.is6GHzBandSupported }
        b.bool(K.WM_STANDARD_11BE, 33) { wm?.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11BE) }
        onArea(Area.WIFI)
        // Bluetooth
        feature(K.PM_BLUETOOTH, PackageManager.FEATURE_BLUETOOTH)
        feature(K.PM_BLUETOOTH_LE, PackageManager.FEATURE_BLUETOOTH_LE)
        b.num(K.BT_ADAPTER_STATE, 1) { adapter?.state }
        b.bool(K.BT_EXTENDED_ADV, 26) { adapter?.isLeExtendedAdvertisingSupported }
        b.bool(K.BT_2M_PHY, 26) { adapter?.isLe2MPhySupported }
        b.bool(K.BT_CODED_PHY, 26) { adapter?.isLeCodedPhySupported }
        b.num(K.BT_LE_AUDIO, 33) { adapter?.isLeAudioSupported }
        onArea(Area.BLUETOOTH)
        // GNSS
        val lm = context.getSystemService(LocationManager::class.java)
        feature(K.PM_LOCATION_GPS, PackageManager.FEATURE_LOCATION_GPS)
        b.bool(K.GNSS_MEASUREMENTS, 31) { lm?.gnssCapabilities?.hasMeasurements() }
        b.bool(K.GNSS_NAV_MESSAGES, 31) { lm?.gnssCapabilities?.hasNavigationMessages() }
        b.bool(K.GNSS_ANTENNA_INFO, 31) { lm?.gnssCapabilities?.hasAntennaInfo() }
        b.text(K.GNSS_HW_MODEL, 28) { lm?.gnssHardwareModelName }
        b.num(K.GNSS_HW_YEAR, 28) { lm?.gnssYearOfHardware }
        onArea(Area.GNSS)
        // Other
        feature(K.PM_USB_HOST, PackageManager.FEATURE_USB_HOST)
        onArea(Area.OTHER)
        b.answers.toMap()
    }
}
