package com.rfwalker.core.model

import com.rfwalker.core.source.Reading
import com.rfwalker.core.units.Dbm

/** Everything the Bluetooth source emits: BLE adverts and one [BleScanInfo] per batch. */
sealed interface BtReading : Reading

/**
 * One BLE advertisement as `ScanResult` gave it. Raw platform values only; company names, AD-type names, beacon
 * decodes and the address kind are derived in `:core/ble`.
 *
 * - [addressType] is `BluetoothDevice.getAddressType()` (API 35: 0 public, 1 random, 0xFF anonymous, 0xFFFF unknown);
 *   null below API 35.
 * - [rssiDbm] is `ScanResult.getRssi()`; null when the platform sent 127 = "not available" (some extended adverts,
 *   e.g. Windows Swift Pair on the S24). Such an advert still counts as seen; it just has no signal value.
 * - [timestampNs] is `ScanResult.getTimestampNanos()` (elapsed realtime ns when the advert was received).
 * - [txPowerDbm] is `ScanResult.getTxPower()` (extended adverts; null when 127 = not present).
 * - [advTxPowerDbm] is `ScanRecord.getTxPowerLevel()` (the TX power AD field; null when absent).
 * - [advertiseFlags] is `ScanRecord.getAdvertiseFlags()` (null when -1 = absent).
 * - [primaryPhy]/[secondaryPhy] are `BluetoothDevice.PHY_LE_*` codes (secondary 0 = unused); [advertisingSid] 255 =
 *   none; [periodicIntervalUnits] 0 = none, else × 1.25 ms; [dataStatus] 0 complete, 1 truncated.
 * - [rawBytes] is `ScanRecord.getBytes()`, every AD structure as sent (parsed by `AdParser`).
 * - [cachedName] and [deviceType] need BLUETOOTH_CONNECT; null without it.
 * - [platformText] is `ScanResult.toString()`, kept for the raw dump.
 */
data class BleAdvReading(
    val address: String,
    val rssiDbm: Dbm?,
    val timestampNs: Long,
    val addressType: Int? = null,
    val name: String? = null,
    val cachedName: String? = null,
    val deviceType: Int? = null,
    val txPowerDbm: Int? = null,
    val advTxPowerDbm: Int? = null,
    val advertiseFlags: Int? = null,
    val manufacturerData: List<ManufacturerData> = emptyList(),
    val serviceUuids: List<String> = emptyList(),
    val serviceData: List<ServiceData> = emptyList(),
    val solicitationUuids: List<String> = emptyList(),
    val connectable: Boolean? = null,
    val legacy: Boolean? = null,
    val primaryPhy: Int? = null,
    val secondaryPhy: Int? = null,
    val advertisingSid: Int? = null,
    val periodicIntervalUnits: Int? = null,
    val dataStatus: Int? = null,
    val rawBytes: ByteArray? = null,
    val platformText: String? = null,
) : BtReading {
    override fun equals(other: Any?): Boolean =
        other is BleAdvReading && address == other.address && rssiDbm == other.rssiDbm && timestampNs == other.timestampNs &&
            addressType == other.addressType && name == other.name && cachedName == other.cachedName &&
            deviceType == other.deviceType && txPowerDbm == other.txPowerDbm && advTxPowerDbm == other.advTxPowerDbm &&
            advertiseFlags == other.advertiseFlags && manufacturerData == other.manufacturerData &&
            serviceUuids == other.serviceUuids && serviceData == other.serviceData &&
            solicitationUuids == other.solicitationUuids && connectable == other.connectable && legacy == other.legacy &&
            primaryPhy == other.primaryPhy && secondaryPhy == other.secondaryPhy && advertisingSid == other.advertisingSid &&
            periodicIntervalUnits == other.periodicIntervalUnits && dataStatus == other.dataStatus &&
            (rawBytes?.contentEquals(other.rawBytes) ?: (other.rawBytes == null)) && platformText == other.platformText

    override fun hashCode(): Int = (address.hashCode() * 31 + timestampNs.hashCode()) * 31 + (rssiDbm?.value ?: 0)

    companion object {
        const val ADDRESS_TYPE_PUBLIC = 0
        const val ADDRESS_TYPE_RANDOM = 1
        const val ADDRESS_TYPE_ANONYMOUS = 0xFF
        const val ADDRESS_TYPE_UNKNOWN = 0xFFFF
    }
}

/** Manufacturer-specific data: the 16-bit company ID and the bytes after it. */
class ManufacturerData(val companyId: Int, val bytes: ByteArray) {
    override fun equals(other: Any?) = other is ManufacturerData && companyId == other.companyId && bytes.contentEquals(other.bytes)
    override fun hashCode() = companyId * 31 + bytes.contentHashCode()
    override fun toString() = "ManufacturerData(0x%04X, %d bytes)".format(companyId, bytes.size)
}

/** Service data: the service UUID (as text, 128-bit form) and its bytes. */
class ServiceData(val uuid: String, val bytes: ByteArray) {
    override fun equals(other: Any?) = other is ServiceData && uuid == other.uuid && bytes.contentEquals(other.bytes)
    override fun hashCode() = uuid.hashCode() * 31 + bytes.contentHashCode()
    override fun toString() = "ServiceData($uuid, ${bytes.size} bytes)"
}

/**
 * State of the BLE scan itself, one per batch: whether the platform scan runs, scan starts in the last 30 s (the
 * Android limit is 5), when the running scan started, the last `onScanFailed` code, and whether this phone supports
 * extended advertising (so the scan asked for all PHYs and non-legacy adverts). [advertsInBatch] counts callbacks.
 * [filteredTo] is the number of addresses the running scan is limited to (`ScanFilter`), null when unfiltered.
 */
data class BleScanInfo(
    val scanning: Boolean,
    val startsInWindow: Int,
    val totalStarts: Int,
    val scanStartedNs: Long?,
    val lastFailureCode: Int?,
    val extendedScan: Boolean?,
    val advertsInBatch: Int,
    val lingering: Boolean = false,
    val filteredTo: Int? = null,
) : BtReading

/**
 * One classic (BR/EDR) device from `ACTION_FOUND` during "Scan classic". [rssiDbm] is `EXTRA_RSSI` (null when the
 * platform sent `Short.MIN_VALUE`). [majorClass]/[deviceClass] come from `BluetoothClass` (null when none).
 * [deviceType] is `BluetoothDevice.getType()` (1 classic, 2 LE, 3 dual, 0 unknown).
 */
data class ClassicDeviceReading(
    val address: String,
    val name: String?,
    val rssiDbm: Dbm?,
    val majorClass: Int?,
    val deviceClass: Int?,
    val deviceType: Int?,
    val elapsedNs: Long,
    val platformText: String? = null,
) : BtReading
