package com.rfwalker.app.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.demo.DemoGnssExtrasGateway
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.radio.gnss.AndroidGnssExtrasGateway
import com.rfwalker.app.radio.gnss.GnssExtrasGateway
import com.rfwalker.app.radio.gnss.GnssMeasurementController
import com.rfwalker.app.radio.gnss.GnssMeasurementUiState
import com.rfwalker.core.gnss.MapsLink
import com.rfwalker.core.model.GnssAntenna
import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssPhoneInfo
import com.rfwalker.app.radio.gnss.GnssStreamController
import com.rfwalker.core.gnss.NavMessageLog
import com.rfwalker.core.gnss.NmeaFixInfo
import com.rfwalker.core.gnss.NmeaLog
import com.rfwalker.core.model.NavMessageReading
import com.rfwalker.core.model.NmeaSentence
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NmeaView(
    val recent: List<NmeaSentence> = emptyList(),
    val counts: Map<String, Long> = emptyMap(),
    val total: Long = 0,
    val badChecksums: Long = 0,
    val fix: NmeaFixInfo = NmeaFixInfo(),
)

data class NavView(
    val recent: List<NavMessageReading> = emptyList(),
    val counts: Map<Int, Long> = emptyMap(),
    val total: Long = 0,
    val unverified: Long = 0,
)

/**
 * GNSS extras for the GNSS screen: raw measurements (Measurements page), phone GNSS info + antenna listener (Phone
 * page) and the recent fixes for the Maps link. Every registration is driven by the screen's settled page and
 * removed when the page changes or the screen goes away.
 */
@HiltViewModel
class GnssViewModel @Inject constructor(
    private val registry: SourceRegistry,
    private val real: AndroidGnssExtrasGateway,
    private val demo: DemoGnssExtrasGateway,
) : ViewModel() {
    private fun gateway(): GnssExtrasGateway = if (registry.demoMode.value) demo else real

    private val measurements = GnssMeasurementController(SystemClock::elapsedRealtimeNanos) { RfwLog.i(it) }
    val measurementState: StateFlow<GnssMeasurementUiState> = measurements.state

    fun showMeasurements(on: Boolean) = if (on) measurements.start(gateway()) else measurements.stop()
    fun setFullTracking(on: Boolean) = measurements.setFullTracking(on)

    /** NMEA: runs while the GNSS screen shows (the summary card's fix type comes from GSA). */
    private val nmeaLog = NmeaLog()
    private val nmea = GnssStreamController<NmeaSentence, NmeaView>(
        "NMEA", NmeaView(), nmeaLog::add,
        { NmeaView(nmeaLog.recent(), nmeaLog.counts(), nmeaLog.total, nmeaLog.badChecksums, nmeaLog.fix) },
        nmeaLog::clear, SystemClock::elapsedRealtimeNanos, { RfwLog.i(it) },
    )
    val nmeaState: StateFlow<GnssStreamController.Ui<NmeaView>> = nmea.state
    fun showNmea(on: Boolean) = if (on) nmea.start { gateway().startNmea(it) } else nmea.stop()

    /** Navigation messages: only while the Messages page shows. */
    private val navLog = NavMessageLog()
    private val nav = GnssStreamController<NavMessageReading, NavView>(
        "navigation messages", NavView(), navLog::add,
        { NavView(navLog.recent(), navLog.counts(), navLog.total, navLog.unverified) },
        navLog::clear, SystemClock::elapsedRealtimeNanos, { RfwLog.i(it) },
    )
    val navState: StateFlow<GnssStreamController.Ui<NavView>> = nav.state
    fun showNav(on: Boolean) = if (on) nav.start { gateway().startNavMessages(it) } else nav.stop()

    private val _phone = MutableStateFlow<GnssPhoneInfo?>(null)
    val phoneInfo: StateFlow<GnssPhoneInfo?> = _phone.asStateFlow()
    private val _antennas = MutableStateFlow<List<GnssAntenna>?>(null)
    /** From the antenna-info listener; null until it reports (the Phone page then shows the list read with the rest). */
    val listenerAntennas: StateFlow<List<GnssAntenna>?> = _antennas.asStateFlow()
    private var antennaHandle: AutoCloseable? = null

    fun showPhone(on: Boolean) {
        antennaHandle?.let { runCatching { it.close() } }
        antennaHandle = null
        if (!on) return
        val g = gateway()
        _phone.value = runCatching { g.phoneInfo() }.getOrNull()
        antennaHandle = runCatching { g.startAntennaInfo { _antennas.value = it } }.getOrNull()
    }

    /** Fixes of the last [MapsLink.WINDOW_NS], memory only, for the "Maps link" button. */
    private val recentFixes = ArrayDeque<GnssFixReading>()
    private val _bestFix = MutableStateFlow<GnssFixReading?>(null)
    val bestRecentFix: StateFlow<GnssFixReading?> = _bestFix.asStateFlow()

    init {
        viewModelScope.launch {
            registry.gnss.readings.collect { batch ->
                val fix = batch.items.filterIsInstance<GnssFixReading>().lastOrNull() ?: return@collect
                synchronized(recentFixes) {
                    if (recentFixes.lastOrNull()?.fixElapsedNs != fix.fixElapsedNs) recentFixes.addLast(fix)
                    val now = SystemClock.elapsedRealtimeNanos()
                    while (recentFixes.isNotEmpty() && now - recentFixes.first().fixElapsedNs > MapsLink.WINDOW_NS) recentFixes.removeFirst()
                    _bestFix.value = MapsLink.best(recentFixes, now)
                }
            }
        }
        // Real and demo data must not mix. Only the data is cleared here: the screen's effects are keyed on demo
        // mode and already stop and re-register with the right gateway (stopping here as well raced with that
        // restart and left NMEA stopped, emulator 2026-11-05). Late items from the old gateway are dropped by the
        // controllers' session counters. Phone info is re-read by the effect.
        viewModelScope.launch {
            registry.demoMode.drop(1).collect {
                measurements.clear()
                nmea.clear(); nav.clear()
                _antennas.value = null
                synchronized(recentFixes) { recentFixes.clear() }
                _bestFix.value = null
            }
        }
    }

    override fun onCleared() {
        measurements.stop()
        nmea.stop()
        nav.stop()
        showPhone(false)
    }
}
