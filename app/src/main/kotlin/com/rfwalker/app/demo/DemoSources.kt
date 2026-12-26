package com.rfwalker.app.demo

import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.SourceRates
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.GnssEngineInfo
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.Plmn
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.RawIe
import com.rfwalker.core.model.RegistrationEntry
import com.rfwalker.core.model.IfaceCounters
import com.rfwalker.core.model.WifiNetInfo
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.BaseRadioSource
import com.rfwalker.core.source.Reading
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.units.Db
import com.rfwalker.core.units.DbHz
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Demo data is fake by design. It lives only behind the Demo mode toggle. */
abstract class DemoSource<T : Reading>(
    id: SourceId,
    private val scope: CoroutineScope,
    private val time: TimeSource,
    /** Read before every wait, so a low-power recording slows demo data as it slows the real radios. */
    private val periodMs: () -> Long = { 1000L },
) : BaseRadioSource<T>(id) {
    private var job: Job? = null

    override fun onStarted() {
        setStatus(SourceStatus.Running)
        job = scope.launch {
            while (isActive) {
                emit(ReadingBatch(time.elapsedNs(), time.wallMs(), generate()))
                delay(periodMs()) // never spin: one batch per period
            }
        }
    }

    override fun onStopped() {
        job?.cancel()
        job = null
    }

    protected abstract fun generate(): List<T>
}

/** Bounded random walk step. */
internal fun walk(value: Double, step: Double, lo: Double, hi: Double): Double =
    (value + Random.nextDouble(-step, step)).coerceIn(lo, hi)

@Singleton
class DemoCellularSource @Inject constructor(
    @AppScope scope: CoroutineScope,
    private val clock: TimeSource,
    rates: SourceRates,
) : DemoSource<SimCellReading>(SourceId.CELLULAR, scope, clock, rates::cellularMs) {
    private class Sim(
        val subId: Int, val slot: Int, val carrier: String, val plmn: Plmn, val isData: Boolean,
        var rsrp: Double, var pci: Int, var cellId: Long,
    )

    private val sims = listOf(
        Sim(1, 0, "Demo Carrier A", Plmn("001", "01"), true, -92.0, 101, 20_001_001L),
        Sim(2, 1, "Demo Carrier B", Plmn("001", "02"), false, -101.0, 245, 31_004_007L),
    )

    override fun generate(): List<SimCellReading> = sims.map { sim ->
        // Real cells always carry the platform's measurement time; demo cells are "measured" when generated.
        val measuredNs = clock.elapsedNs()
        sim.rsrp = walk(sim.rsrp, 2.5, -120.0, -65.0)
        if (Random.nextInt(300) == 0) { // occasional handover (about one per 10 min, so Track can follow a cell)
            sim.pci = Random.nextInt(0, 504)
            sim.cellId += Random.nextInt(1, 200)
        }
        val signal = CellSignal(
            rsrpDbm = Dbm(sim.rsrp.toInt()),
            rsrqDb = Db(walk(-11.0, 3.0, -20.0, -5.0)),
            sinrDb = Db(walk(12.0, 6.0, -5.0, 30.0)),
            cqi = Random.nextInt(6, 15), cqiTableIndex = 1, timingAdvance = 4,
            level = ((sim.rsrp + 125) / 12).toInt().coerceIn(0, 4), asu = (sim.rsrp + 140).toInt().coerceIn(0, 97),
        )
        val serving = CellObservation(
            CellIdentity(
                Rat.LTE, sim.plmn.mcc, sim.plmn.mnc, 4000, sim.cellId, sim.pci, 1300, listOf(3), 20000,
                operatorLong = sim.carrier, operatorShort = sim.carrier.substringAfterLast(' '),
                additionalPlmns = if (sim.isData) emptyList() else listOf("00103"),
            ),
            signal, true, measuredNs, "demo", connectionStatus = 1,
        )
        val nsa = sim.isData // the data SIM pretends to be on 5G NSA, with NR values only from SignalStrength
        // The other SIM shows carrier aggregation B3 + B1 and Wi-Fi calling (PS on WLAN).
        val secondary = if (nsa) null else CellObservation(
            CellIdentity(Rat.LTE, sim.plmn.mcc, sim.plmn.mnc, 4000, sim.cellId + 1, (sim.pci + 1) % 504, 300, listOf(1), null),
            CellSignal(rsrpDbm = Dbm(sim.rsrp.toInt() - 6), rsrqDb = Db(-13.0), level = 2),
            false, measuredNs, "demo", connectionStatus = 2,
        )
        val numeric = sim.plmn.mcc + sim.plmn.mnc
        val registrations = listOf(
            RegistrationEntry(
                domain = 1, transport = 1, accessNetworkTech = 13, availableServices = listOf(1, 3, 5),
                registeredPlmn = numeric, isRegistered = true, isRoaming = false, networkRegistered = true,
                networkRoaming = false, rejectCause = 0, nonTerrestrial = false, rawDump = "demo CS",
            ),
            if (nsa) RegistrationEntry(
                domain = 2, transport = 1, accessNetworkTech = 13, availableServices = listOf(2, 6),
                registeredPlmn = numeric, isRegistered = true, isRoaming = false, rawDump = "demo PS",
            ) else RegistrationEntry(
                domain = 2, transport = 2, accessNetworkTech = 18, availableServices = listOf(2, 1, 3),
                isRegistered = true, rawDump = "demo PS on WLAN (Wi-Fi calling)",
            ),
        )
        SimCellReading(
            subscriptionId = sim.subId,
            slotIndex = sim.slot,
            carrier = sim.carrier,
            simPlmn = sim.plmn,
            isDataSim = sim.isData,
            service = ServiceInfo(
                inService = true, roaming = false, operatorName = sim.carrier, state = 0,
                operatorShort = sim.carrier.substringAfterLast(' '), operatorNumeric = numeric,
                isManualSelection = false, isSearching = false, channelNumber = 1300, duplexMode = 1,
                cellBandwidthsKhz = if (nsa) listOf(20000) else listOf(20000, 10000), nonTerrestrial = false,
                registrations = registrations, rawDump = "demo ServiceState",
            ),
            displayOverride = if (nsa) DisplayOverride.NR_NSA else DisplayOverride.LTE_CA,
            cells = listOfNotNull(serving, secondary),
            signalLegs = listOfNotNull(
                CellSignalLeg(Rat.LTE, signal),
                if (nsa) CellSignalLeg(
                    Rat.NR,
                    CellSignal(
                        rsrpDbm = Dbm((sim.rsrp + 4).toInt()), sinrDb = signal.sinrDb, level = 3, asu = 50,
                        csiCqiReport = listOf(Random.nextInt(7, 15)), csiCqiTableIndex = 2, timingAdvanceMicros = 9,
                    ),
                ) else null,
            ),
            rawSignalStrength = null,
            displayNetworkType = 13,
            data = DataInfo(
                dataState = if (sim.isData) 2 else 0, dataNetworkType = 13,
                dataActivity = if (sim.isData) Random.nextInt(0, 4) else 0, callState = 0, activeDataSubId = 1,
                userMobileDataEnabled = true, voiceNetworkTypeNow = 13, dataNetworkTypeNow = if (sim.isData) 13 else 0,
                dataEnabled = sim.isData,
            ),
        )
    }
}

@Singleton
class DemoWifiSource @Inject constructor(
    @AppScope scope: CoroutineScope,
    time: TimeSource,
    private val rates: SourceRates,
) : DemoSource<WifiReading>(SourceId.WIFI, scope, time, rates::wifiLinkMs) {
    private class Ap(
        val ssid: String?, val bssid: String, val freq: Double, var rssi: Double,
        val width: Int = 0, val center0: Int = 0, val center1: Int = 0, val standard: Int = 5,
        val caps: String = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]",
    )

    private var demoRx = 0L
    private var demoTx = 0L
    private val DEMO_NET = WifiNetInfo(
        interfaceName = "wlan0", ipv4 = listOf("192.168.1.23/24"), ipv6 = listOf("fe80::1c2b:3aff:fe4d:5e6f/64"),
        gateways = listOf("192.168.1.1"), dnsServers = listOf("192.168.1.1", "8.8.8.8"), privateDnsActive = false,
        mtu = 1500, dhcpServer = "192.168.1.1", validated = true, captivePortal = false, notMetered = true,
        estDownKbps = 120_000, estUpKbps = 40_000,
    )

    /** Fake information elements so the AP details and raw dump have something to show in demo mode. */
    private fun demoIes(i: Int, load: Pair<Int, Int>?): List<RawIe> {
        fun ie(id: Int, vararg b: Int, ext: Int = 0) = RawIe(id, ext, ByteArray(b.size) { b[it].toByte() })
        fun wpsTlv(type: Int, s: String) = intArrayOf(type shr 8, type and 0xFF, 0, s.length) + s.map { it.code }
        val out = ArrayList<RawIe>()
        out += ie(7, 'E'.code, 'G'.code, 'I'.code, 1, 13, 20)
        load?.let { (sta, util) -> out += ie(11, sta and 0xFF, sta shr 8, util, 0, 0) }
        out += ie(35, 17 + i, 0) // TPC report: tx power, link margin
        out += ie(45, *IntArray(26).also { it[3] = 0xFF; if (i % 2 == 0) it[4] = 0xFF })
        if (i >= 3) out += ie(191, 0, 0, 0, 0, 0xFA, 0xFF, 0, 0, 0, 0, 0, 0)
        if (i in 3..5) out += ie(255, *IntArray(21).also { it[17] = 0xFA; it[18] = 0xFF }, ext = 35)
        if (i == 5) out += ie(255, 0, 0, ext = 108)
        if (i == 0 || i == 3) {
            out += ie(54, 0x12, 0x34, 0x01)
            out += ie(70, 0x02, 0, 0, 0, 0)
            out += ie(127, *IntArray(9).also { it[2] = 1 shl 3 })
            out += ie(221, *(intArrayOf(0x00, 0x50, 0xF2, 0x04) + wpsTlv(0x1021, "DemoRouter Inc") + wpsTlv(0x1023, "DR-AX3000") + wpsTlv(0x1024, "v2")))
        }
        out += ie(221, 0x00, 0x10, 0x18, 0x02, 0x00) // Broadcom vendor element
        return out
    }

    /** Fake BSS Load per AP index (station count, utilisation raw 0–255); null = AP sends none. */
    private val DEMO_BSS_LOAD: List<Pair<Int, Int>?> =
        listOf(5 to 120, 2 to 90, null, 12 to 60, 3 to 40, 8 to 180, null, null)

    private val aps = listOf(
        Ap("Demo-Home-2G", "02:00:00:00:00:01", 2412.0, -48.0, 1, 2422, 0, 4),
        Ap("Demo-Home-2G", "02:00:00:00:00:02", 2437.0, -61.0, 0, 0, 0, 4),
        Ap("Neighbor-AP", "02:00:00:00:00:03", 2462.0, -77.0, 0, 0, 0, 4),
        Ap("Demo-Home-5G", "02:00:00:00:00:04", 5180.0, -52.0, 2, 5210, 0, 6),
        Ap("Demo-Home-5G", "02:00:00:00:00:05", 5745.0, -66.0, 2, 5775, 0, 6),
        Ap("Office", "02:00:00:00:00:06", 5240.0, -73.0, 1, 5230, 0, 5, "[WPA2-EAP/SHA1-CCMP][ESS]"),
        Ap("Demo-6E", "02:00:00:00:00:07", 5955.0, -58.0, 3, 6025, 0, 8, "[RSN-SAE-CCMP][ESS]"),
        Ap(null, "02:00:00:00:00:08", 6135.0, -82.0, 0, 6135, 0, 6, "[RSN-OWE-CCMP][ESS]"),
    )

    override fun generate(): List<WifiReading> {
        val scan = aps.mapIndexed { i, ap ->
            ap.rssi = walk(ap.rssi, 2.0, -95.0, -35.0)
            val load = DEMO_BSS_LOAD.getOrNull(i) // fixed fake values; some APs send no BSS Load, like real ones
            WifiApReading(
                ap.ssid, ap.bssid, Dbm(ap.rssi.toInt()), Mhz(ap.freq), ap.width, ap.center0, ap.center1,
                ap.standard, ap.caps, null, is80211mcResponder = i == 3 || i == 4, is80211azResponder = i == 6,
                bssLoadStationCount = load?.first, bssLoadUtilizationRaw = load?.second,
                ies = demoIes(i, load),
                securityTypes = if (ap.caps.contains("SAE")) listOf(4) else if (ap.caps.contains("EAP")) listOf(3) else listOf(2),
                apMldMac = if (i == 5) "02:00:00:00:00:50" else null, apMloLinkId = if (i == 5) 1 else null,
                affiliatedMloLinks = if (i == 5) 2 else null,
            )
        }
        val home = aps[3]
        val link = WifiLinkReading(
            home.ssid, home.bssid, Dbm(home.rssi.toInt()), Mhz(home.freq), home.standard,
            linkSpeedMbps = 866, txLinkSpeedMbps = 866, rxLinkSpeedMbps = 780, maxTxSpeedMbps = 1200, maxRxSpeedMbps = 1200,
            currentSecurityType = 2,
            net = DEMO_NET,
            counters = run {
                demoRx += (20_000..2_000_000).random()
                demoTx += (5_000..200_000).random()
                IfaceCounters("wlan0", demoRx, demoTx)
            },
        )
        // Low-power starts no scans, so demo mode shows only the link, as the real source would.
        return if (rates.wifiScans()) scan + link else listOf(link)
    }
}

@Singleton
class DemoGnssSource @Inject constructor(
    @AppScope scope: CoroutineScope,
    private val time: TimeSource,
) : DemoSource<GnssReading>(SourceId.GNSS, scope, time) {
    private class Sat(
        val svid: Int, val c: Constellation, val el: Float, val az: Float, val used: Boolean, var cn0: Double,
        val l1Hz: Double, val l5Hz: Double?,
    )

    private val sats = (1..20).map { i ->
        val c = when (i % 4) { 0 -> Constellation.GALILEO; 1 -> Constellation.GPS; 2 -> Constellation.GLONASS; else -> Constellation.BEIDOU }
        val l1 = when (c) {
            Constellation.GLONASS -> (1602.0 + (i % 13 - 7) * 0.5625) * 1e6
            Constellation.BEIDOU -> 1561.098e6
            else -> 1575.42e6
        }
        // GPS and Galileo satellites with an even SVID also send L5/E5a, like a dual-frequency phone shows them.
        val l5 = if ((c == Constellation.GPS || c == Constellation.GALILEO) && i % 2 == 0 || i % 8 == 1) 1176.45e6 else null
        Sat(i, c, (5 + i * 4).toFloat().coerceAtMost(88f), (i * 47 % 360).toFloat(), i % 3 != 0, 18.0 + i, l1, l5)
    }

    override fun generate(): List<GnssReading> {
        val signals = sats.flatMap { s ->
            s.cn0 = walk(s.cn0, 1.5, 0.0, 48.0)
            val l1 = GnssSatReading(
                s.svid, s.c, DbHz(s.cn0), s.used, s.el, s.az, carrierFreqHz = s.l1Hz,
                basebandCn0DbHz = (s.cn0 - 3).coerceAtLeast(0.0), hasAlmanac = true, hasEphemeris = s.used,
            )
            val l5 = s.l5Hz?.let {
                l1.copy(cn0DbHz = DbHz((s.cn0 - 4).coerceAtLeast(0.0)), carrierFreqHz = it, usedInFix = false,
                    basebandCn0DbHz = (s.cn0 - 7).coerceAtLeast(0.0))
            }
            listOfNotNull(l1, l5)
        }
        val fix = GnssFixReading(
            provider = "gps", latitudeDeg = 51.4779, longitudeDeg = -0.0015, fixTimeMs = time.wallMs(),
            fixElapsedNs = time.elapsedNs(), horizontalAccuracyM = walk(6.0, 2.0, 3.0, 12.0).toFloat(),
            altitudeM = 47.0, verticalAccuracyM = 9f, mslAltitudeM = 1.5, mslAltitudeAccuracyM = 10f,
            speedMps = 0.2f, speedAccuracyMps = 0.5f, bearingDeg = null, isMock = false,
        )
        return signals + fix + GnssEngineInfo(engineRunning = true, ttffMs = 5400, statusCallbacks = ++callbacks)
    }

    private var callbacks = 0L
}
