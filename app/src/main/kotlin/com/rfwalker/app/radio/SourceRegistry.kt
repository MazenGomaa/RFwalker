package com.rfwalker.app.radio

import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.ui.TrackSources
import com.rfwalker.app.demo.DemoBleSource
import com.rfwalker.app.demo.DemoCellularSource
import com.rfwalker.app.demo.DemoGnssSource
import com.rfwalker.app.demo.DemoWifiSource
import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.cellular.AndroidTelephonyGateway
import com.rfwalker.app.radio.cellular.RealCellularSource
import com.rfwalker.app.radio.gnss.AndroidGnssGateway
import com.rfwalker.app.radio.gnss.RealGnssSource
import com.rfwalker.app.radio.wifi.AndroidWifiGateway
import com.rfwalker.app.radio.wifi.RealWifiSource
import com.rfwalker.app.settings.SettingsRepository
import com.rfwalker.app.time.TimeSource
import com.rfwalker.app.radio.ble.AndroidBleGateway
import com.rfwalker.app.radio.ble.RealBleSource
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SwitchingSource
import com.rfwalker.core.source.GatedSource
import com.rfwalker.core.source.Reading
import com.rfwalker.core.capability.Feature
import com.rfwalker.app.capability.FeatureGateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One place that hands out the sources. Each is a [SwitchingSource] that swaps between the real
 * implementation and the demo one at runtime when Demo mode changes. Cellular is real since
 * Phase 1, Wi-Fi since Phase 2, GNSS and Bluetooth since Phase 3.
 */
@Singleton
class SourceRegistry @Inject constructor(
    settings: SettingsRepository,
    demoCellular: DemoCellularSource,
    demoWifi: DemoWifiSource,
    demoBle: DemoBleSource,
    demoGnss: DemoGnssSource,
    gateway: AndroidTelephonyGateway,
    wifiGateway: AndroidWifiGateway,
    gnssGateway: AndroidGnssGateway,
    bleGateway: AndroidBleGateway,
    time: TimeSource,
    rates: SourceRates,
    private val gates: FeatureGateHolder,
    @AppScope private val scope: CoroutineScope,
) : TrackSources {
    /**
     * A real source the capability gate cut never starts, whoever holds it (screens, Survey, Track, recording). The
     * gate is read at each start; demo sources are not gated (demo mode ignores cuts).
     */
    private fun <T : Reading> gated(f: Feature, real: RadioSource<T>): RadioSource<T> =
        GatedSource(real, { gates.gate.value.isOn(f) }, scope)

    override val demoMode: StateFlow<Boolean> = settings.demoMode.stateIn(scope, SharingStarted.Eagerly, false)

    /** Null until DataStore has loaded, so the Wi-Fi source can tell "not loaded yet" from "saved as false". */
    private val savedThrottlingOff: StateFlow<Boolean?> =
        settings.wifiThrottlingOff.map<Boolean, Boolean?> { it }.stateIn(scope, SharingStarted.Eagerly, null)

    override val cellular: RadioSource<SimCellReading> =
        SwitchingSource(
            SourceId.CELLULAR,
            gated(Feature.CELLULAR, RealCellularSource(gateway, time, scope, refreshIntervalMs = rates::cellularMs, log = { RfwLog.i(it) })),
            demoCellular, demoMode, scope,
        )
    override val wifi: RadioSource<WifiReading> =
        SwitchingSource(
            SourceId.WIFI,
            gated(Feature.WIFI, RealWifiSource(
                wifiGateway, time, scope, linkIntervalMs = rates::wifiLinkMs, log = { RfwLog.i(it) },
                savedThrottlingOff = { savedThrottlingOff.value },
                saveThrottlingOff = { off -> scope.launch { settings.setWifiThrottlingOff(off) } },
                scansAllowed = rates::wifiScans,
            )),
            demoWifi, demoMode, scope,
        )
    /** Real since Phase 3: one long scan, lingers 15 s after the last screen leaves, 5 starts per 30 s at most. */
    private val realBle = RealBleSource(bleGateway, time, scope, log = { RfwLog.i(it) })
    private val demoBleSource = demoBle
    override val ble: RadioSource<BtReading> = SwitchingSource(SourceId.BLE, gated(Feature.BLE_SCAN, realBle), demoBle, demoMode, scope)

    /** Limits the BLE scan to [addresses] (null = unfiltered); set on both real and demo so a demo switch keeps it. */
    fun setBleFilter(addresses: Set<String>?) {
        realBle.setAddressFilter(addresses)
        demoBleSource.setAddressFilter(addresses)
    }
    /** Real since Phase 3: runs only while held, stops the GNSS engine at once when released. */
    override val gnss: RadioSource<GnssReading> =
        SwitchingSource(
            SourceId.GNSS,
            gated(Feature.GNSS, RealGnssSource(gnssGateway, time, scope, log = { RfwLog.i(it) })),
            demoGnss, demoMode, scope,
        )

    init {
        // Everything that changes in the background goes to the debug log.
        scope.launch { demoMode.collect { RfwLog.i("Demo mode = $it") } }
        listOf<RadioSource<*>>(cellular, wifi, ble, gnss).forEach { source ->
            scope.launch { source.status.collect { RfwLog.i("${source.id} status -> $it") } }
        }
    }
}
