package com.rfwalker.app.radio.ble

import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.ClassicDeviceReading

/** BLE scan callbacks. Called on a binder/main thread; the source only buffers them. */
interface BleScanListener {
    fun onAdverts(adverts: List<BleAdvReading>)

    /** `ScanCallback.onScanFailed` code (1 already started … 6 scanning too frequently). */
    fun onFailed(code: Int)
}

/**
 * The Android BLE scan API behind an interface with plain types, so [RealBleSource] can be tested with a fake.
 * The real one is [AndroidBleGateway].
 */
interface BleGateway {
    /** Permissions without which no scan result arrives (BLUETOOTH_SCAN, and location: see 13-open-questions.md). */
    fun missingPermissions(): List<String>

    fun hasBle(): Boolean
    fun isEnabled(): Boolean

    /** Location services on (the Bluetooth stack drops scan results without it unless `neverForLocation`). */
    fun isLocationEnabled(): Boolean

    /** True when the controller supports extended advertising: the scan then asks for all PHYs and non-legacy adverts. */
    fun extendedScanSupported(): Boolean

    /**
     * One LOW_LATENCY / ALL_MATCHES scan. [addresses] null = unfiltered; otherwise one `ScanFilter` per address (the
     * platform then reports only those devices, also with the screen off). Closing the handle stops it.
     * Throws SecurityException.
     */
    fun startScan(listener: BleScanListener, addresses: Set<String>?): AutoCloseable
}

interface ClassicListener {
    fun onFound(device: ClassicDeviceReading)
    fun onFinished()
}

/** Classic (BR/EDR) inquiry, only on the user's "Scan classic" tap (about 12 s). */
interface ClassicGateway {
    /** Starts `BluetoothAdapter.startDiscovery()`. Closing the handle cancels it. Throws when it cannot start. */
    fun startDiscovery(listener: ClassicListener): AutoCloseable
}
