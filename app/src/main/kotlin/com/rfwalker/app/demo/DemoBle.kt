package com.rfwalker.app.demo

import android.os.SystemClock
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.ble.ClassicGateway
import com.rfwalker.app.radio.ble.ClassicListener
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BleScanInfo
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.model.ClassicDeviceReading
import com.rfwalker.core.model.ManufacturerData
import com.rfwalker.core.model.ServiceData
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.units.Dbm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
private fun hex(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
private fun uuid16(s: Int) = "0000%04x-0000-1000-8000-00805f9b34fb".format(s)

/** Builds advert bytes the way a device sends them: (length, type, data) structures. */
private fun ad(vararg structures: Pair<Int, ByteArray>): ByteArray =
    structures.fold(ByteArray(0)) { acc, (type, data) -> acc + byteArrayOf((data.size + 1).toByte(), type.toByte()) + data }

/** Fake BLE devices (demo mode only): one per decoder the app knows, a rotating address and an extended advert. */
@Singleton
class DemoBleSource @Inject constructor(
    @AppScope scope: CoroutineScope,
    private val time: TimeSource,
) : DemoSource<BtReading>(SourceId.BLE, scope, time) {
    private class Dev(
        val address: String, val type: Int, var rssi: Double, val perSecond: Int,
        val name: String? = null, val mfr: List<ManufacturerData> = emptyList(), val services: List<String> = emptyList(),
        val serviceData: List<ServiceData> = emptyList(), val flags: Int? = 0x06, val tx: Int? = null,
        val connectable: Boolean = true, val legacy: Boolean = true, val secondaryPhy: Int = 0, val sid: Int = 255,
        val appearance: Int? = null,
    )

    private val devs = listOf(
        Dev("C4:7A:11:00:00:01", 1, -55.0, 10, name = "Demo Tag", services = listOf(uuid16(0x180F)), tx = 4, appearance = 0x0200),
        Dev("4B:12:9F:3C:00:02", 1, -63.0, 8, mfr = listOf(ManufacturerData(0x004C, hex("1005031C0B2A18"))), connectable = false),
        Dev("00:1A:7D:DA:71:03", 0, -70.0, 2, name = "Demo Speaker", services = listOf(uuid16(0x184E), uuid16(0x1844)),
            serviceData = listOf(ServiceData(uuid16(0xFE2C), b(0x00, 0x12, 0x34)))),
        Dev("D2:00:00:00:00:04", 1, -74.0, 1, mfr = listOf(ManufacturerData(0x004C,
            hex("0215" + "E2C56DB5DFFB48D2B060D0F5A71096E0" + "0001" + "0102" + "C5"))), connectable = false),
        Dev("E1:00:00:00:00:05", 1, -81.0, 1, services = listOf(uuid16(0xFEAA)),
            serviceData = listOf(ServiceData(uuid16(0xFEAA), hex("00EB" + "0102030405060708090A" + "0B0C0D0E0F10"))), connectable = false),
        Dev("E1:00:00:00:00:06", 1, -83.0, 1, services = listOf(uuid16(0xFEAA)),
            serviceData = listOf(ServiceData(uuid16(0xFEAA), hex("2000" + "0BB8" + "1880" + "00000064" + "000003E8"))), connectable = false),
        Dev("F0:00:00:00:00:07", 1, -68.0, 3, name = "Demo Laptop", mfr = listOf(ManufacturerData(0x0006, b(0x03, 0x00, 0x80)))),
        Dev("1A:00:00:00:00:08", 1, -90.0, 4, flags = null, connectable = false),
        Dev("C9:00:00:00:00:09", 1, -66.0, 2, name = "Demo Watch (LE 2M)", legacy = false, secondaryPhy = 2, sid = 3,
            mfr = listOf(ManufacturerData(0x0075, b(0x42, 0x04, 0x01))), tx = 0, appearance = 0x00C0),
    )

    /** Demo of the scan filter: only these addresses are "seen" (null = all). */
    @Volatile private var filter: Set<String>? = null

    fun setAddressFilter(addresses: Set<String>?) {
        val wanted = addresses?.map { it.uppercase() }?.toSet()?.takeIf { it.isNotEmpty() }
        if (wanted == filter) return
        filter = wanted
        RfwLog.i(if (wanted == null) "Demo BLE filter off" else "Demo BLE filter on: ${wanted.size} address(es)")
    }

    override fun generate(): List<BtReading> {
        val now = time.elapsedNs()
        val f = filter
        val adverts = devs.filter { f == null || it.address.uppercase() in f }.flatMap { d ->
            d.rssi = walk(d.rssi, 3.0, -100.0, -40.0)
            (0 until d.perSecond).map { i ->
                val raw = ad(
                    *listOfNotNull(
                        d.flags?.let { 0x01 to b(it) },
                        d.name?.let { 0x09 to it.toByteArray() },
                        d.tx?.let { 0x0A to b(it) },
                        d.appearance?.let { 0x19 to b(it and 0xFF, it shr 8) },
                        if (d.services.isNotEmpty()) 0x03 to d.services.flatMap { s -> val v = s.substring(4, 8).toInt(16); listOf(v and 0xFF, v shr 8) }.let { l -> ByteArray(l.size) { l[it].toByte() } } else null,
                    ).toTypedArray(),
                    *d.serviceData.map { sd -> val v = sd.uuid.substring(4, 8).toInt(16); 0x16 to (b(v and 0xFF, v shr 8) + sd.bytes) }.toTypedArray(),
                    *d.mfr.map { m -> 0xFF to (b(m.companyId and 0xFF, m.companyId shr 8) + m.bytes) }.toTypedArray(),
                )
                BleAdvReading(
                    address = d.address, rssiDbm = Dbm((d.rssi + Random.nextInt(-3, 4)).toInt()),
                    timestampNs = now - (d.perSecond - i) * 1_000_000_000L / d.perSecond,
                    addressType = d.type, name = d.name, txPowerDbm = if (d.legacy) null else d.tx, advTxPowerDbm = d.tx,
                    advertiseFlags = d.flags, manufacturerData = d.mfr, serviceUuids = d.services, serviceData = d.serviceData,
                    connectable = d.connectable, legacy = d.legacy, primaryPhy = 1, secondaryPhy = d.secondaryPhy,
                    advertisingSid = d.sid, periodicIntervalUnits = 0, dataStatus = 0, rawBytes = raw,
                    platformText = "demo ScanResult{device=${d.address}}",
                )
            }
        }
        return adverts + BleScanInfo(true, 1, 1, startedNs, null, true, adverts.size, filteredTo = f?.size)
    }

    private val startedNs = time.elapsedNs()
}

/** Fake classic discovery: three devices over about 4 s, then finished. */
@Singleton
class DemoClassicGateway @Inject constructor(@AppScope private val scope: CoroutineScope) : ClassicGateway {
    override fun startDiscovery(listener: ClassicListener): AutoCloseable {
        val job = scope.launch {
            val found = listOf(
                ClassicDeviceReading("00:1A:7D:DA:71:03", "Demo Speaker", Dbm(-71), 0x0400, 0x0418, 3, 0),
                ClassicDeviceReading("00:23:45:67:89:AB", "Demo Car Kit", Dbm(-84), 0x0400, 0x0420, 1, 0),
                ClassicDeviceReading("00:23:45:67:89:CD", null, null, 0x0100, 0x010C, 1, 0),
            )
            for (d in found) {
                delay(1_200)
                listener.onFound(d.copy(elapsedNs = SystemClock.elapsedRealtimeNanos(), platformText = "demo ACTION_FOUND ${d.address}"))
            }
            delay(800)
            listener.onFinished()
        }
        return AutoCloseable { job.cancel() }
    }
}
