package com.rfwalker.core.model

import com.rfwalker.core.ble.RssiSample
import com.rfwalker.core.units.Dbm

/**
 * This phone's Bluetooth adapter (`BluetoothAdapter` getters, `PackageManager` features), read on request. Raw
 * platform values; null = API level too low, no permission, or the call threw. [leAudioCode] and the two broadcast
 * codes are `BluetoothStatusCodes` ints (10 supported, 11 not supported, …). [profileStates] = `BluetoothProfile` id →
 * `getProfileConnectionState`.
 */
data class BtPhoneInfo(
    val elapsedNs: Long,
    val state: Int?,
    val name: String?,
    val address: String?,
    val scanMode: Int?,
    val discovering: Boolean?,
    val discoverableTimeoutS: Long?,
    val le2mPhy: Boolean?,
    val leCodedPhy: Boolean?,
    val leExtendedAdvertising: Boolean?,
    val lePeriodicAdvertising: Boolean?,
    val leMaxAdvertisingDataBytes: Int?,
    val multipleAdvertisement: Boolean?,
    val offloadedFiltering: Boolean?,
    val offloadedScanBatching: Boolean?,
    val leAudioCode: Int?,
    val leAudioBroadcastSourceCode: Int?,
    val leAudioBroadcastAssistantCode: Int?,
    val maxConnectedAudioDevices: Int?,
    val profileStates: List<Pair<Int, Int?>>,
    val features: List<Pair<String, Boolean>>,
)

/**
 * One bonded (paired) device from `getBondedDevices()`. [connectedProfiles] = `BluetoothProfile` ids whose proxy
 * lists this device as connected. [type] is `getType()`, [addressType] `getAddressType()` (API 35).
 */
data class BondedDeviceReading(
    val address: String,
    val name: String?,
    val alias: String?,
    val type: Int?,
    val majorClass: Int?,
    val deviceClass: Int?,
    val bondState: Int?,
    val addressType: Int?,
    val uuids: List<String>,
    val connectedProfiles: List<Int>,
    val a2dpPlaying: Boolean?,
    val headsetAudioConnected: Boolean?,
    val leAudioGroupId: Int?,
    val elapsedNs: Long,
    val platformText: String?,
)

/**
 * Paired devices plus phone-wide profile values. [a2dpCodecs] = `BluetoothA2dp.getSupportedCodecTypes()` (API 35) as
 * "name (id 0x…)" with the platform's own name and 64-bit codec id; headset features API 31.
 */
data class PairedSnapshot(
    val devices: List<BondedDeviceReading>,
    val a2dpCodecs: List<String>?,
    val headsetNoiseReduction: Boolean?,
    val headsetVoiceRecognition: Boolean?,
    val elapsedNs: Long,
)

/**
 * One GATT characteristic. [properties]/[permissions] are the raw bit fields; [value] the bytes of the last read
 * (null = not read or failed), [readStatus] the `BluetoothGatt.GATT_*` status of that read, [readNs] elapsed time.
 */
data class GattCharReading(
    val serviceUuid: String,
    val serviceInstance: Int,
    val uuid: String,
    val instance: Int,
    val properties: Int,
    val permissions: Int,
    val value: ByteArray?,
    val readStatus: Int?,
    val readNs: Long?,
    val reading: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = other is GattCharReading &&
        serviceUuid == other.serviceUuid && serviceInstance == other.serviceInstance && uuid == other.uuid &&
        instance == other.instance && properties == other.properties && permissions == other.permissions &&
        (if (value == null) other.value == null else other.value != null && value.contentEquals(other.value)) &&
        readStatus == other.readStatus && readNs == other.readNs && reading == other.reading

    override fun hashCode(): Int {
        var h = uuid.hashCode()
        h = 31 * h + serviceInstance
        h = 31 * h + instance
        h = 31 * h + (value?.contentHashCode() ?: 0)
        h = 31 * h + (readStatus ?: -1)
        h = 31 * h + reading.hashCode()
        return h
    }
}

data class GattServiceReading(
    val uuid: String,
    val instance: Int,
    val primary: Boolean,
    val characteristics: List<GattCharReading>,
)

enum class GattPhase { IDLE, CONNECTING, DISCOVERING, CONNECTED, DISCONNECTED, FAILED }

/** The Connect page: one GATT client's state. RSSI = `readRemoteRssi` while connected; MTU and PHY as negotiated. */
data class GattSnapshot(
    val address: String? = null,
    val phase: GattPhase = GattPhase.IDLE,
    val lastStatus: Int? = null,
    val services: List<GattServiceReading> = emptyList(),
    val rssiDbm: Dbm? = null,
    val rssiNs: Long? = null,
    val rssiHistory: List<RssiSample> = emptyList(),
    val mtuBytes: Int? = null,
    val txPhy: Int? = null,
    val rxPhy: Int? = null,
    val connectedNs: Long? = null,
    val message: String? = null,
)
