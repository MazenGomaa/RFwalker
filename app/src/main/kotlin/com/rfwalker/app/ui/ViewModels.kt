package com.rfwalker.app.ui

import com.rfwalker.app.settings.DEFAULT_SESSION_SOURCES
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.ble.StarredBle
import com.rfwalker.core.source.RateSettings
import com.rfwalker.app.settings.LocalThresholds
import com.rfwalker.app.settings.ThresholdHolder
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.app.recording.RecordingManager
import com.rfwalker.app.recording.RecordingState

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.radio.SourceRegistry
import com.rfwalker.app.radio.cellular.CalibrationStore
import com.rfwalker.app.radio.cellular.CellularHistory
import com.rfwalker.app.settings.SettingsRepository
import com.rfwalker.app.settings.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import com.rfwalker.app.export.Storage
import com.rfwalker.app.export.StorageInfo
import com.rfwalker.app.BuildConfig
import com.rfwalker.app.debug.DebugLogExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** App-wide UI state: theme, demo mode and keep-screen-on. */
@HiltViewModel
class MainViewModel @Inject constructor(
    private val settings: SettingsRepository,
    registry: SourceRegistry,
    recording: RecordingManager,
    private val storageInfo: StorageInfo,
    private val thresholdHolder: ThresholdHolder,
    private val debugLog: DebugLogExporter,
) : ViewModel() {
    /** Quality thresholds in force (build 23a), provided to every screen as [LocalThresholds]. */
    val thresholds: StateFlow<ThresholdSet> = thresholdHolder.thresholds
    fun setThresholds(s: ThresholdSet) { viewModelScope.launch { thresholdHolder.set(s) } }

    private val _storage = MutableStateFlow<Storage?>(null)
    /** Settings > Storage; null until read. */
    val storage: StateFlow<Storage?> = _storage

    fun refreshStorage() { viewModelScope.launch { _storage.value = withContext(Dispatchers.IO) { storageInfo.read() } } }

    fun clearExportCache() {
        viewModelScope.launch {
            _storage.value = withContext(Dispatchers.IO) { storageInfo.exportFiles.clear(); storageInfo.read() }
        }
    }

    /** For the top-bar recording indicator. */
    val recording: StateFlow<RecordingState> = recording.state
    val theme: StateFlow<ThemeMode> = settings.theme.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.DARK)
    val keepScreenOn: StateFlow<Boolean> = settings.keepScreenOn.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Comes from the registry so the UI and the sources always agree on the mode. */
    val demoMode: StateFlow<Boolean> = registry.demoMode
    val cellOffsets: StateFlow<Map<Int, Int>> = settings.cellOffsetsDb.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun setCellOffset(slot: Int, db: Int) { viewModelScope.launch { settings.setCellOffsetDb(slot, db) } }
    fun setDemoMode(enabled: Boolean) { viewModelScope.launch { settings.setDemoMode(enabled) } }
    fun setTheme(mode: ThemeMode) { viewModelScope.launch { settings.setTheme(mode) } }
    fun setKeepScreenOn(enabled: Boolean) { viewModelScope.launch { settings.setKeepScreenOn(enabled) } }

    val storeGnssPosition: StateFlow<Boolean> = settings.storeGnssPosition.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setStoreGnssPosition(on: Boolean) { viewModelScope.launch { settings.setStoreGnssPosition(on) } }

    /** Settings > Rates & sources (build 23a). */
    val rateSettings: StateFlow<RateSettings> = settings.rateSettings.stateIn(viewModelScope, SharingStarted.Eagerly, RateSettings())
    fun setRateSettings(r: RateSettings) { viewModelScope.launch { settings.setRateSettings(r) } }
    val recordSources: StateFlow<Set<SourceId>> =
        settings.lastSessionSources.stateIn(viewModelScope, SharingStarted.Eagerly, DEFAULT_SESSION_SOURCES)
    fun setRecordSources(s: Set<SourceId>) { viewModelScope.launch { settings.setLastSessionSources(s) } }
    val recordLowPower: StateFlow<Boolean> = settings.lastLowPower.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setRecordLowPower(on: Boolean) { viewModelScope.launch { settings.setLastLowPower(on) } }

    // Settings > Watched & starred (build 23b): straight from DataStore, in range or not.
    val watchedSsids: StateFlow<Set<String>> = settings.watchedSsids.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    fun setSsidWatched(ssid: String, on: Boolean) { viewModelScope.launch { settings.setSsidWatched(ssid, on) } }
    val starredList: StateFlow<List<StarredBle>> = settings.starredList.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun setStarred(d: StarredBle, on: Boolean) { viewModelScope.launch { settings.setStarred(d.address, d.name, d.kind, on) } }

    // Settings > Diagnostics (build 23b): the "Keep a debug log" switch and the log files the app keeps.
    val keepDebugLog: StateFlow<Boolean> = settings.debugLog.stateIn(viewModelScope, SharingStarted.Eagerly, BuildConfig.DEBUG)
    fun setKeepDebugLog(on: Boolean) { viewModelScope.launch { settings.setDebugLog(on) } }
    private val _savedLogBytes = MutableStateFlow<Long?>(null)
    /** Null until read. */
    val savedLogBytes: StateFlow<Long?> = _savedLogBytes
    fun refreshSavedLog() { viewModelScope.launch { _savedLogBytes.value = withContext(Dispatchers.IO) { debugLog.savedBytes() } } }
    fun deleteSavedLog() {
        viewModelScope.launch {
            _savedLogBytes.value = withContext(Dispatchers.IO) { debugLog.deleteSaved(); debugLog.savedBytes() }
        }
    }
}

/** Gives the tab screens their sources. Screens hold a source only while visible. */
@HiltViewModel
class SourcesViewModel @Inject constructor(
    registry: SourceRegistry,
    val cellularHistory: CellularHistory,
    val calibration: CalibrationStore,
    private val settings: SettingsRepository,
) : ViewModel() {
    val cellOffsets: StateFlow<Map<Int, Int>> = settings.cellOffsetsDb.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    fun setCellOffset(slot: Int, db: Int) { viewModelScope.launch { settings.setCellOffsetDb(slot, db) } }

    val cellular = registry.cellular
    val wifi = registry.wifi
    val ble = registry.ble
    val gnss = registry.gnss
    val demoMode: StateFlow<Boolean> = registry.demoMode
}
