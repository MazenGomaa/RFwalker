package com.rfwalker.app.radio.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.rfwalker.core.ble.BleRssi
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.ClassicDeviceReading
import com.rfwalker.core.model.ManufacturerData
import com.rfwalker.core.model.ServiceData
import com.rfwalker.core.units.Dbm
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Provider
import com.rfwalker.app.capability.FeatureGateHolder
import com.rfwalker.core.capability.Feature
import javax.inject.Singleton

/**
 * Public `BluetoothLeScanner` / `BluetoothAdapter` API only (05-bluetooth.md). BLUETOOTH_SCAN is required; without
 * BLUETOOTH_CONNECT the cached name and device type are "—". The app declares no `neverForLocation`, so the Bluetooth
 * stack also wants fine location and location services on (see 13-open-questions.md, 2026-11-05).
 */
@Singleton
class AndroidBleGateway @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gates: Provider<FeatureGateHolder>,
) : BleGateway, ClassicGateway {
    private val adapter: BluetoothAdapter? get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private val hasConnect: Boolean get() = Build.VERSION.SDK_INT < 31 || granted(Manifest.permission.BLUETOOTH_CONNECT)

    override fun missingPermissions(): List<String> {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return needed.filterNot(::granted)
    }

    override fun hasBle(): Boolean =
        adapter != null && context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    override fun isEnabled(): Boolean = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    override fun isLocationEnabled(): Boolean =
        context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    /** Extended (non-legacy) scan only when the platform supports it AND the capability gate has it on this run. */
    override fun extendedScanSupported(): Boolean =
        gates.get().gate.value.isOn(Feature.BLE_EXTENDED_SCAN) &&
            runCatching { adapter?.isLeExtendedAdvertisingSupported == true }.getOrDefault(false)

    @SuppressLint("MissingPermission") // the source checks missingPermissions() first; SecurityException is caught there
    override fun startScan(listener: BleScanListener, addresses: Set<String>?): AutoCloseable {
        val a = adapter ?: throw IllegalStateException("No Bluetooth adapter")
        val scanner = a.bluetoothLeScanner ?: throw IllegalStateException("BLE scanner unavailable (Bluetooth off?)")
        val ext = extendedScanSupported()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setReportDelay(0)
            .apply { if (ext) { setLegacy(false); setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED) } }
            .build()
        val connect = hasConnect
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = listener.onAdverts(listOf(toReading(result, connect)))
            override fun onBatchScanResults(results: MutableList<ScanResult>) = listener.onAdverts(results.map { toReading(it, connect) })
            override fun onScanFailed(errorCode: Int) = listener.onFailed(errorCode)
        }
        // Address filters are offloaded to the controller, which keeps matching while the screen is off.
        // Only the one-argument form is public API (the address-type overload is a system API, checked against
        // api-versions.xml in build 20b); whether it matches random static addresses is open (P4-9).
        val filters = addresses?.map { ScanFilter.Builder().setDeviceAddress(it.uppercase()).build() }
        scanner.startScan(filters, settings, callback)
        return AutoCloseable { runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) } }
    }

    @SuppressLint("MissingPermission")
    private fun toReading(r: ScanResult, connect: Boolean): BleAdvReading {
        val d = r.device
        val rec = r.scanRecord
        val mfr = rec?.manufacturerSpecificData?.let { sa -> (0 until sa.size()).map { ManufacturerData(sa.keyAt(it), sa.valueAt(it) ?: ByteArray(0)) } }
        return BleAdvReading(
            address = d.address,
            rssiDbm = BleRssi.of(r.rssi), // 127 = not available: no value, the advert still counts
            timestampNs = r.timestampNanos,
            addressType = if (Build.VERSION.SDK_INT >= 35) runCatching { d.addressType }.getOrNull() else null,
            name = rec?.deviceName,
            cachedName = if (connect) runCatching { d.name }.getOrNull() else null,
            deviceType = if (connect) runCatching { d.type }.getOrNull() else null,
            txPowerDbm = r.txPower.takeIf { it != ScanResult.TX_POWER_NOT_PRESENT },
            advTxPowerDbm = rec?.txPowerLevel?.takeIf { it != Int.MIN_VALUE },
            advertiseFlags = rec?.advertiseFlags?.takeIf { it != -1 },
            manufacturerData = mfr.orEmpty(),
            serviceUuids = rec?.serviceUuids?.map { it.toString() }.orEmpty(),
            serviceData = rec?.serviceData?.map { (k, v) -> ServiceData(k.toString(), v ?: ByteArray(0)) }.orEmpty(),
            solicitationUuids = if (Build.VERSION.SDK_INT >= 29) rec?.serviceSolicitationUuids?.map { it.toString() }.orEmpty() else emptyList(),
            connectable = r.isConnectable,
            legacy = r.isLegacy,
            primaryPhy = r.primaryPhy,
            secondaryPhy = r.secondaryPhy,
            advertisingSid = r.advertisingSid,
            periodicIntervalUnits = r.periodicAdvertisingInterval,
            dataStatus = r.dataStatus,
            rawBytes = rec?.bytes,
            platformText = r.toString(),
        )
    }

    @SuppressLint("MissingPermission")
    override fun startDiscovery(listener: ClassicListener): AutoCloseable {
        val a = adapter ?: throw IllegalStateException("No Bluetooth adapter")
        if (!a.isEnabled) throw IllegalStateException("Bluetooth is off")
        val connect = hasConnect
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val d: BluetoothDevice = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)) ?: return
                        val cls: BluetoothClass? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_CLASS, BluetoothClass::class.java)
                        else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_CLASS)
                        val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                        val name = intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: if (connect) runCatching { d.name }.getOrNull() else null
                        listener.onFound(
                            ClassicDeviceReading(
                                address = d.address,
                                name = name,
                                rssiDbm = if (rssi == Short.MIN_VALUE) null else Dbm(rssi.toInt()),
                                majorClass = cls?.majorDeviceClass,
                                deviceClass = cls?.deviceClass,
                                deviceType = if (connect) runCatching { d.type }.getOrNull() else null,
                                elapsedNs = SystemClock.elapsedRealtimeNanos(),
                                platformText = "device=${d.address} rssi=$rssi class=$cls name=$name",
                            ),
                        )
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> listener.onFinished()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        val ok = try { a.startDiscovery() } catch (e: RuntimeException) { runCatching { context.unregisterReceiver(receiver) }; throw e }
        if (!ok) {
            runCatching { context.unregisterReceiver(receiver) }
            throw IllegalStateException("startDiscovery returned false")
        }
        return AutoCloseable {
            runCatching { a.cancelDiscovery() }
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}
