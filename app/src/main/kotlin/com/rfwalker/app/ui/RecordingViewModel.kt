package com.rfwalker.app.ui

import com.rfwalker.app.debug.RfwLog
import kotlinx.coroutines.CoroutineScope
import com.rfwalker.app.di.AppScope
import com.rfwalker.core.source.RateSettings
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.data.MetricStatEntity
import com.rfwalker.app.radio.SourceRates
import com.rfwalker.app.recording.RecordingManager
import com.rfwalker.app.recording.RecordingService
import com.rfwalker.app.recording.RecordingState
import com.rfwalker.app.recording.SessionStore
import com.rfwalker.app.recording.StartRequest
import com.rfwalker.app.settings.SettingsRepository
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.EXTRAS_METRIC
import com.rfwalker.core.survey.SessionKind
import com.rfwalker.core.survey.SurveyMetric
import com.rfwalker.core.survey.SurveyStats
import com.rfwalker.core.survey.TIMED_LENGTH_DEFAULT_S
import com.rfwalker.core.survey.TargetKey
import com.rfwalker.core.survey.againName
import com.rfwalker.core.survey.defaultSessionName
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.util.Locale
import javax.inject.Inject

/** Pre-check sheet rules (pure, JVM-tested). */
object PreCheckRules {
    val RECORDABLE: List<SourceId> = listOf(SourceId.CELLULAR, SourceId.WIFI, SourceId.BLE, SourceId.GNSS)

    /** Sources a low-power recording does not hold: GNSS, and Bluetooth when no device is starred. */
    fun offInLowPower(starred: Int): Set<SourceId> = if (starred > 0) setOf(SourceId.GNSS) else setOf(SourceId.BLE, SourceId.GNSS)

    /** Last choice, or all four the first time (or when nothing recordable was saved). */
    fun initialSources(saved: Set<SourceId>?): Set<SourceId> =
        saved?.filter { it in RECORDABLE }?.toSet()?.takeIf { it.isNotEmpty() } ?: RECORDABLE.toSet()

    /** [rates] = the user's rates (Settings > Rates & sources), so the notes name the rates really used. */
    fun lowPowerNotes(lowPower: Boolean, starred: Int, rates: RateSettings): List<String> = if (!lowPower) emptyList() else listOf(
        "Cellular every ${rates.cellLowMs / 1_000} s",
        "Wi-Fi link every ${rates.linkLowMs / 1_000} s, " + if (rates.lowPowerScans) "scans on" else "no scans",
        if (starred > 0) "Bluetooth: starred devices only ($starred)" else "Bluetooth off: no starred devices",
        "GNSS off",
    )

    /** A name, and at least one source that will really record. */
    fun canStart(sources: Set<SourceId>, name: String, lowPower: Boolean, starred: Int): Boolean {
        val effective = if (lowPower) sources - offInLowPower(starred) else sources
        return name.isNotBlank() && effective.isNotEmpty()
    }
}

/** One line of the result card. */
data class ResultLine(val label: String, val value: String)

/** Result-card text from the stored statistics (pure, JVM-tested). */
object ResultSummary {
    private val CELL_PRIMARY = listOf(SurveyMetric.NR_SS_RSRP, SurveyMetric.LTE_RSRP, SurveyMetric.UMTS_RSCP, SurveyMetric.GSM_RSSI)

    private fun num(v: Double): String = String.format(Locale.ROOT, "%.0f", v).replace("-", "−")

    fun label(targetKey: String): String = when (val t = TargetKey.parse(targetKey)) {
        is TargetKey.CellSim -> "SIM${t.simNumber}"
        TargetKey.WifiConnected -> "Wi-Fi"
        is TargetKey.WifiSsid -> "Wi-Fi ${t.ssid}"
        is TargetKey.Ble -> "BLE ${t.address}"
        TargetKey.Gnss -> "GNSS"
        null -> targetKey
    }

    /** Per target, its primary metric: median, p10 and n; "insufficient data" under 3 values. */
    fun lines(stats: List<MetricStatEntity>): List<ResultLine> =
        stats.filter { it.metric != EXTRAS_METRIC }.groupBy { it.targetKey }.toSortedMap().mapNotNull { (key, rows) ->
            val primary = when (TargetKey.parse(key)) {
                is TargetKey.CellSim -> rows.filter { SurveyMetric.fromCode(it.metric) in CELL_PRIMARY }.maxByOrNull { it.n }
                TargetKey.Gnss -> rows.firstOrNull { it.metric == SurveyMetric.GNSS_TOP4_CN0.code }
                else -> rows.firstOrNull { it.metric == SurveyMetric.WIFI_RSSI.code || it.metric == SurveyMetric.BLE_RSSI.code }
            } ?: return@mapNotNull null
            val rat = SurveyMetric.fromCode(primary.metric)?.rat?.name
            val median = primary.median
            val value = if (primary.n < SurveyStats.MIN_N || median == null) "insufficient data (n ${primary.n})"
            else listOfNotNull(
                listOfNotNull(rat, "${num(median)} ${primary.unit}").joinToString(" "),
                primary.p10?.let { "p10 ${num(it)}" },
                "n ${primary.n}",
            ).joinToString(" · ")
            ResultLine(label(key), value)
        }

    /** "3 handovers · no service 10 %" per SIM. */
    fun cellExtras(stats: List<MetricStatEntity>): List<Pair<String, String>> =
        stats.filter { it.metric == EXTRAS_METRIC && it.targetKey.startsWith("CELL:") }.sortedBy { it.targetKey }.mapNotNull { s ->
            val json = s.extraJson ?: return@mapNotNull null
            val ho = number(json, "handovers")?.toInt() ?: return@mapNotNull null
            val ns = number(json, "noServicePct") ?: 0.0
            label(s.targetKey) to "$ho handover${if (ho == 1) "" else "s"} · no service ${String.format(Locale.ROOT, "%.0f", ns)} %"
        }

    /** A top-level number of our own small JSON objects (no JSON library in JVM tests). */
    fun number(json: String, key: String): Double? =
        Regex("\"" + Regex.escape(key) + "\":(-?[0-9.Ee+-]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull()
}

/** Recording UI: pre-check, live card, result card, low-power banner. All actions go to [RecordingManager]. */
@HiltViewModel
class RecordingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val manager: RecordingManager,
    private val store: SessionStore,
    private val settings: SettingsRepository,
    private val rates: SourceRates,
    @AppScope private val appScope: CoroutineScope,
) : ViewModel() {
    val state: StateFlow<RecordingState> = manager.state
    val lowPower: StateFlow<Boolean> = rates.lowPower
    val fastWhileOpen: StateFlow<Set<SourceId>> = rates.fastWhileOpen

    val lastSources: StateFlow<Set<SourceId>?> =
        settings.lastSessionSources.map<Set<SourceId>, Set<SourceId>?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Number of starred BLE devices (they decide whether low power keeps Bluetooth). */
    val starredCount: StateFlow<Int> =
        settings.starredBle.map { it.size }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    /** Null until read, so the Record screen does not start with a wrong Low-power choice. */
    val lastLowPower: StateFlow<Boolean?> =
        settings.lastLowPower.map<Boolean, Boolean?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val rateSettings: StateFlow<RateSettings> =
        settings.rateSettings.stateIn(viewModelScope, SharingStarted.Eagerly, RateSettings())
    val lastTimedLengthS: StateFlow<Int> =
        settings.lastTimedLengthS.stateIn(viewModelScope, SharingStarted.Eagerly, TIMED_LENGTH_DEFAULT_S)
    val batteryAsked: StateFlow<Boolean?> =
        settings.batteryAsked.map<Boolean, Boolean?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val samsungTipShown: StateFlow<Boolean?> =
        settings.samsungTipShown.map<Boolean, Boolean?> { it }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Throttling not known to be off: about 1 scan per 30 s (4 per 2 minutes). */
    val wifiThrottled: StateFlow<Boolean> =
        settings.wifiThrottlingOff.map { !it }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun defaultName(kind: SessionKind): String = defaultSessionName(kind, LocalTime.now())

    /**
     * Runs on the app scope: Start leaves the Record screen at once, which clears this ViewModel, and a start cancelled
     * half-way left a session row that never recorded (seen on the emulator, build 23a).
     */
    fun start(req: StartRequest) {
        appScope.launch {
            runCatching { manager.start(req) }
                .onSuccess { RecordingService.start(context) }
                .onFailure { RfwLog.w("Recording not started: $it") }
        }
    }

    /** TIMED result → a new session with the same length, sources and low-power, name "Kitchen 2". */
    fun again(f: RecordingState.Finished) {
        viewModelScope.launch {
            val name = againName(f.name, store.sessionNames())
            start(StartRequest(f.kind, name, f.lengthS, f.sources, f.lowPower))
        }
    }

    fun setBatteryAsked() { viewModelScope.launch { settings.setBatteryAsked(true) } }
    fun setSamsungTipShown() { viewModelScope.launch { settings.setSamsungTipShown(true) } }

    fun pause() = manager.pause()
    fun resume() = manager.resume()
    fun stop() = manager.stop()
    fun cancel() = manager.cancel()
    fun extend() = manager.extendTimed()
    fun dismissResult() = manager.dismissResult()
    fun mark(note: String?) { viewModelScope.launch { manager.mark(note) } }
    /** In-app Mark: timed at the tap; the note is added afterwards. Returns the marker number. */
    suspend fun markNow(): Int = manager.mark(null)
    fun setMarkerNote(number: Int, note: String) = manager.setMarkerNote(number, note)
    fun fastWhileOpen(id: SourceId, on: Boolean) = manager.fastWhileOpen(id, on)
}
