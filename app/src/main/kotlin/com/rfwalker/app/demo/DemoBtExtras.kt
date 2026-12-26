package com.rfwalker.app.demo

import android.os.SystemClock
import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.ble.BtInfoGateway
import com.rfwalker.app.radio.ble.GattGateway
import com.rfwalker.app.radio.ble.GattHandle
import com.rfwalker.app.radio.ble.GattListener
import com.rfwalker.core.model.BondedDeviceReading
import com.rfwalker.core.model.BtPhoneInfo
import com.rfwalker.core.model.GattCharReading
import com.rfwalker.core.model.GattServiceReading
import com.rfwalker.core.model.PairedSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

private fun u16(s: Int) = "0000%04x-0000-1000-8000-00805f9b34fb".format(s)
private const val VENDOR_SVC = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
private const val VENDOR_CHAR = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"

/** Fake phone adapter and two paired devices (demo mode only). */
@Singleton
class DemoBtInfoGateway @Inject constructor() : BtInfoGateway {
    override fun phoneInfo() = BtPhoneInfo(
        elapsedNs = SystemClock.elapsedRealtimeNanos(), state = 12, name = "Demo phone", address = "02:00:00:00:00:00",
        scanMode = 21, discovering = false, discoverableTimeoutS = 120, le2mPhy = true, leCodedPhy = true,
        leExtendedAdvertising = true, lePeriodicAdvertising = true, leMaxAdvertisingDataBytes = 1650,
        multipleAdvertisement = true, offloadedFiltering = true, offloadedScanBatching = true, leAudioCode = 10,
        leAudioBroadcastSourceCode = 10, leAudioBroadcastAssistantCode = 11, maxConnectedAudioDevices = 2,
        profileStates = listOf(1 to 2, 2 to 2, 21 to 0, 22 to 0),
        features = listOf("android.hardware.bluetooth" to true, "android.hardware.bluetooth_le" to true,
            "android.hardware.bluetooth_le.channel_sounding" to false, "android.software.companion_device_setup" to true),
    )

    override fun paired(onResult: (PairedSnapshot) -> Unit): AutoCloseable {
        val now = SystemClock.elapsedRealtimeNanos()
        onResult(
            PairedSnapshot(
                devices = listOf(
                    BondedDeviceReading("00:1A:7D:DA:71:03", "Demo Speaker", "Kitchen speaker", 3, 0x0400, 0x0418, 12, 0,
                        listOf(u16(0x110B), u16(0x111E), u16(0x184E)), listOf(1, 2), true, false, null, now, "demo bonded"),
                    BondedDeviceReading("C4:7A:11:00:00:01", "Demo Tag", null, 2, 0x1F00, 0x1F00, 12, 1,
                        listOf(u16(0x180F)), listOf(7), null, null, null, now, "demo bonded"),
                ),
                a2dpCodecs = listOf("SBC (id 0x0)", "AAC (id 0x2)", "LDAC (id 0xAA4F)"),
                headsetNoiseReduction = true, headsetVoiceRecognition = true, elapsedNs = now,
            ),
        )
        return AutoCloseable {}
    }
}

/**
 * Fake GATT device (demo mode only): Generic Access, Device Information, Battery 87 %, TX power −8 dBm and a vendor
 * service whose characteristic answers "insufficient authentication" (5), so the "needs pairing" row shows.
 */
@Singleton
class DemoGattGateway @Inject constructor(@AppScope private val scope: CoroutineScope) : GattGateway {
    private fun ch(svc: String, sInst: Int, uuid: String, inst: Int, props: Int) = GattCharReading(svc, sInst, uuid, inst, props, 0, null, null, null)

    private val services = listOf(
        GattServiceReading(u16(0x1800), 1, true, listOf(
            ch(u16(0x1800), 1, u16(0x2A00), 2, 0x02), ch(u16(0x1800), 1, u16(0x2A01), 4, 0x02), ch(u16(0x1800), 1, u16(0x2A04), 6, 0x02),
        )),
        GattServiceReading(u16(0x180A), 10, true, listOf(
            ch(u16(0x180A), 10, u16(0x2A29), 11, 0x02), ch(u16(0x180A), 10, u16(0x2A24), 13, 0x02),
            ch(u16(0x180A), 10, u16(0x2A26), 15, 0x02), ch(u16(0x180A), 10, u16(0x2A50), 17, 0x02),
        )),
        GattServiceReading(u16(0x180F), 20, true, listOf(ch(u16(0x180F), 20, u16(0x2A19), 21, 0x12))),
        GattServiceReading(u16(0x1804), 30, true, listOf(ch(u16(0x1804), 30, u16(0x2A07), 31, 0x02))),
        GattServiceReading(VENDOR_SVC, 40, true, listOf(ch(VENDOR_SVC, 40, VENDOR_CHAR, 41, 0x12), ch(VENDOR_SVC, 40, "6e400002-b5a3-f393-e0a9-e50e24dcca9e", 43, 0x0C))),
    )

    private val values: Map<Int, ByteArray> = mapOf(
        2 to "Demo Tag".toByteArray(), 4 to byteArrayOf(0x00, 0x02), 6 to byteArrayOf(6, 0, 12, 0, 0, 0, 0xC8.toByte(), 0),
        11 to "RF Walker Demo Co.".toByteArray(), 13 to "TAG-1".toByteArray(), 15 to "1.4.2".toByteArray(),
        17 to byteArrayOf(1, 0x4C, 0, 2, 0x20, 1, 1), 21 to byteArrayOf(87), 31 to byteArrayOf(-8),
    )

    override fun connect(address: String, addressType: Int?, listener: GattListener): GattHandle {
        val jobs = mutableListOf<Job>()
        fun later(ms: Long, f: () -> Unit) { jobs += scope.launch { delay(ms); f() } }
        later(700) { listener.onConnection(0, true) }
        var rssi = -55.0
        return object : GattHandle {
            override fun discoverServices(): Boolean { later(400) { listener.onServices(0, services) }; return true }
            override fun read(serviceInstance: Int, charInstance: Int): Boolean {
                later(80) {
                    if (charInstance == 41) listener.onRead(serviceInstance, charInstance, 5, null)
                    else listener.onRead(serviceInstance, charInstance, 0, values[charInstance] ?: byteArrayOf(0x01, 0x02))
                }
                return true
            }
            override fun readRssi(): Boolean {
                rssi = (rssi + Random.nextDouble(-2.0, 2.0)).coerceIn(-75.0, -45.0)
                later(30) { listener.onRssi(0, rssi.toInt()) }
                return true
            }
            override fun requestMtu(mtuBytes: Int): Boolean { later(50) { listener.onMtu(0, 247) }; return true }
            override fun readPhy(): Boolean { later(30) { listener.onPhy(0, 2, 2) }; return true }
            override fun close() { jobs.forEach { it.cancel() } }
        }
    }
}
