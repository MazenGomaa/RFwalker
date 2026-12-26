package com.rfwalker.app.radio.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.annotation.ChecksSdkIntAtLeast
import com.rfwalker.core.model.BondedDeviceReading
import com.rfwalker.core.model.BtPhoneInfo
import com.rfwalker.core.model.GattCharReading
import com.rfwalker.core.model.GattServiceReading
import com.rfwalker.core.model.PairedSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Public `BluetoothAdapter`, profile-proxy and `BluetoothGatt` API (build 16). Every getter is wrapped: an API level
 * below the one listed in the plan, a missing BLUETOOTH_CONNECT or a throw gives null ("—"). Never pairs, writes or
 * subscribes (owner decision 2026-11-09).
 */
@Singleton
@SuppressLint("MissingPermission") // the Bluetooth feature gate asks BLUETOOTH_CONNECT first; SecurityException → null
class AndroidBtExtrasGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : BtInfoGateway, GattGateway {
    private val manager: BluetoothManager? get() = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = manager?.adapter

    /** [f] runs only from API [minSdk]; Lint reads the annotation (docs/02-architecture.md "API level rule"). */
    @ChecksSdkIntAtLeast(parameter = 0, lambda = 1)
    private inline fun <T> q(minSdk: Int, f: () -> T?): T? = if (Build.VERSION.SDK_INT < minSdk) null else runCatching(f).getOrNull()

    override fun phoneInfo(): BtPhoneInfo {
        val a = adapter
        val pm = context.packageManager
        val profiles = buildList {
            add(BluetoothProfile.HEADSET); add(BluetoothProfile.A2DP)
            if (Build.VERSION.SDK_INT >= 29) add(BluetoothProfile.HEARING_AID)
            if (Build.VERSION.SDK_INT >= 33) add(BluetoothProfile.LE_AUDIO)
        }
        return BtPhoneInfo(
            elapsedNs = SystemClock.elapsedRealtimeNanos(),
            state = q(1) { a?.state },
            name = q(1) { a?.name },
            address = q(1) { a?.address },
            scanMode = q(1) { a?.scanMode },
            discovering = q(1) { a?.isDiscovering },
            discoverableTimeoutS = q(33) { a?.discoverableTimeout?.seconds },
            le2mPhy = q(26) { a?.isLe2MPhySupported },
            leCodedPhy = q(26) { a?.isLeCodedPhySupported },
            leExtendedAdvertising = q(26) { a?.isLeExtendedAdvertisingSupported },
            lePeriodicAdvertising = q(26) { a?.isLePeriodicAdvertisingSupported },
            leMaxAdvertisingDataBytes = q(26) { a?.leMaximumAdvertisingDataLength },
            multipleAdvertisement = q(21) { a?.isMultipleAdvertisementSupported },
            offloadedFiltering = q(21) { a?.isOffloadedFilteringSupported },
            offloadedScanBatching = q(21) { a?.isOffloadedScanBatchingSupported },
            leAudioCode = q(33) { a?.isLeAudioSupported },
            leAudioBroadcastSourceCode = q(33) { a?.isLeAudioBroadcastSourceSupported },
            leAudioBroadcastAssistantCode = q(33) { a?.isLeAudioBroadcastAssistantSupported },
            maxConnectedAudioDevices = q(33) { a?.maxConnectedAudioDevices },
            profileStates = profiles.map { it to q(1) { a?.getProfileConnectionState(it) } },
            features = FEATURES.map { it to pm.hasSystemFeature(it) },
        )
    }

    override fun paired(onResult: (PairedSnapshot) -> Unit): AutoCloseable {
        val a = adapter ?: run { onResult(PairedSnapshot(emptyList(), null, null, null, SystemClock.elapsedRealtimeNanos())); return AutoCloseable {} }
        // Proxies arrive on another thread than the caller's: one lock guards closed, proxies and publishing.
        val lock = Any()
        val proxies = mutableMapOf<Int, BluetoothProfile>()
        var closed = false
        fun publish() = synchronized(lock) { if (!closed) onResult(snapshot(a, proxies)) }
        val wanted = buildList {
            add(BluetoothProfile.HEADSET); add(BluetoothProfile.A2DP)
            if (Build.VERSION.SDK_INT >= 29) add(BluetoothProfile.HEARING_AID)
            if (Build.VERSION.SDK_INT >= 33) add(BluetoothProfile.LE_AUDIO)
        }
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val late = synchronized(lock) {
                    if (!closed) { proxies[profile] = proxy; publish() }
                    closed
                }
                if (late) runCatching { a.closeProfileProxy(profile, proxy) }
            }
            override fun onServiceDisconnected(profile: Int) = synchronized(lock) { proxies.remove(profile); publish() }
        }
        wanted.forEach { p -> runCatching { a.getProfileProxy(context, listener, p) } }
        publish()
        return AutoCloseable {
            val open = synchronized(lock) { closed = true; proxies.toMap().also { proxies.clear() } }
            open.forEach { (p, proxy) -> runCatching { a.closeProfileProxy(p, proxy) } }
        }
    }

    private fun snapshot(a: BluetoothAdapter, proxies: Map<Int, BluetoothProfile>): PairedSnapshot {
        val now = SystemClock.elapsedRealtimeNanos()
        val gattConnected = q(1) { manager?.getConnectedDevices(BluetoothProfile.GATT)?.map { it.address }?.toSet() }.orEmpty()
        val connectedBy: Map<Int, Set<String>> = proxies.mapValues { (_, p) -> q(1) { p.connectedDevices.map { it.address }.toSet() }.orEmpty() }
        val a2dp = proxies[BluetoothProfile.A2DP] as? BluetoothA2dp
        val headset = proxies[BluetoothProfile.HEADSET] as? BluetoothHeadset
        val leAudio = if (Build.VERSION.SDK_INT >= 33) proxies[BluetoothProfile.LE_AUDIO] as? BluetoothLeAudio else null
        val devices = q(1) { a.bondedDevices?.toList() }.orEmpty().map { d ->
            val profiles = connectedBy.filterValues { d.address in it }.keys.toMutableList()
            if (d.address in gattConnected) profiles += BluetoothProfile.GATT
            val cls = q(1) { d.bluetoothClass }
            BondedDeviceReading(
                address = d.address,
                name = q(1) { d.name },
                alias = q(30) { d.alias },
                type = q(18) { d.type },
                majorClass = cls?.majorDeviceClass,
                deviceClass = cls?.deviceClass,
                bondState = q(1) { d.bondState },
                addressType = q(35) { d.addressType },
                uuids = q(15) { d.uuids?.map { it.uuid.toString() } }.orEmpty(),
                connectedProfiles = profiles,
                a2dpPlaying = a2dp?.let { p -> q(1) { if (BluetoothProfile.A2DP in profiles) p.isA2dpPlaying(d) else null } },
                headsetAudioConnected = headset?.let { p -> q(1) { if (BluetoothProfile.HEADSET in profiles) p.isAudioConnected(d) else null } },
                leAudioGroupId = leAudio?.let { p -> q(33) { p.getGroupId(d).takeIf { it != BluetoothLeAudio.GROUP_ID_INVALID } } },
                elapsedNs = now,
                platformText = "device=${d.address} type=${q(18) { d.type }} class=$cls bond=${q(1) { d.bondState }} uuids=${q(15) { d.uuids?.size }}",
            )
        }
        return PairedSnapshot(
            devices = devices,
            a2dpCodecs = a2dp?.let { p -> q(35) { p.supportedCodecTypes.map { "${it.codecName} (id 0x%X)".format(it.codecId) } } },
            headsetNoiseReduction = headset?.let { p -> q(31) { p.connectedDevices.firstOrNull()?.let { p.isNoiseReductionSupported(it) } } },
            headsetVoiceRecognition = headset?.let { p -> q(31) { p.connectedDevices.firstOrNull()?.let { p.isVoiceRecognitionSupported(it) } } },
            elapsedNs = now,
        )
    }

    override fun connect(address: String, addressType: Int?, listener: GattListener): GattHandle {
        val a = adapter ?: throw IllegalStateException("No Bluetooth adapter")
        if (!a.isEnabled) throw IllegalStateException("Bluetooth is off")
        val device: BluetoothDevice = if (Build.VERSION.SDK_INT >= 33 && addressType != null && (addressType == 0 || addressType == 1)) {
            a.getRemoteLeDevice(address, addressType)
        } else a.getRemoteDevice(address)
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) =
                listener.onConnection(status, newState == BluetoothProfile.STATE_CONNECTED)

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) =
                listener.onServices(status, if (status == BluetoothGatt.GATT_SUCCESS) services(gatt) else emptyList())

            override fun onCharacteristicRead(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) =
                listener.onRead(c.service?.instanceId ?: -1, c.instanceId, status, value)

            @Deprecated("API < 33 only")
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                if (Build.VERSION.SDK_INT < 33) listener.onRead(c.service?.instanceId ?: -1, c.instanceId, status, c.value)
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) = listener.onRssi(status, rssi)
            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = listener.onMtu(status, mtu)
            override fun onPhyRead(gatt: BluetoothGatt, txPhy: Int, rxPhy: Int, status: Int) = listener.onPhy(status, txPhy, rxPhy)
        }
        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IllegalStateException("connectGatt returned null")
        return object : GattHandle {
            private var closed = false
            override fun discoverServices() = gatt.discoverServices()
            override fun read(serviceInstance: Int, charInstance: Int): Boolean {
                val c = gatt.services.firstOrNull { it.instanceId == serviceInstance }
                    ?.characteristics?.firstOrNull { it.instanceId == charInstance } ?: return false
                return gatt.readCharacteristic(c)
            }
            override fun readRssi() = gatt.readRemoteRssi()
            override fun requestMtu(mtuBytes: Int) = gatt.requestMtu(mtuBytes)
            override fun readPhy(): Boolean { gatt.readPhy(); return true }
            override fun close() {
                if (closed) return
                closed = true
                runCatching { gatt.disconnect() }
                runCatching { gatt.close() }
            }
        }
    }

    private fun services(gatt: BluetoothGatt): List<GattServiceReading> = gatt.services.map { s ->
        GattServiceReading(
            uuid = s.uuid.toString(), instance = s.instanceId,
            primary = s.type == android.bluetooth.BluetoothGattService.SERVICE_TYPE_PRIMARY,
            characteristics = s.characteristics.map { c ->
                GattCharReading(s.uuid.toString(), s.instanceId, c.uuid.toString(), c.instanceId, c.properties, c.permissions, null, null, null)
            },
        )
    }

    private companion object {
        val FEATURES = listOf(
            "android.hardware.bluetooth", "android.hardware.bluetooth_le",
            "android.hardware.bluetooth_le.channel_sounding", "android.software.companion_device_setup",
        )
    }
}
