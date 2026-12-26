package com.rfwalker.app.settings

import com.rfwalker.core.source.RateSettings
import com.rfwalker.app.radio.RateStore
import android.content.Context
import com.rfwalker.app.BuildConfig
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.rfwalker.core.ble.BleAddressKind
import com.rfwalker.core.ble.BleStars
import com.rfwalker.core.ble.StarredBle
import androidx.datastore.preferences.preferencesDataStore
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.TIMED_LENGTH_DEFAULT_S
import com.rfwalker.core.survey.coerceTimedLengthS
import com.rfwalker.core.track.TrackMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

const val CELL_SLOTS = 4
const val MAX_OFFSET_DB = 15

val DEFAULT_SESSION_SOURCES: Set<SourceId> = setOf(SourceId.CELLULAR, SourceId.WIFI, SourceId.BLE, SourceId.GNSS)

enum class ThemeMode { DARK, LIGHT, SYSTEM }

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : ThresholdStore, RateStore, TrackPrefs {
    private object Keys {
        val demoMode = booleanPreferencesKey("demo_mode")
        val theme = stringPreferencesKey("theme")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val watchedSsids = stringSetPreferencesKey("watched_ssids")
        val starredBle = stringSetPreferencesKey("starred_ble")
        val wifiThrottlingOff = booleanPreferencesKey("wifi_throttling_off_detected")
        val phoneNumberAsked = booleanPreferencesKey("phone_number_permission_asked")
        val storeGnssPosition = booleanPreferencesKey("store_gnss_position")
        val lastSessionSources = stringSetPreferencesKey("last_session_sources")
        val lastTimedLengthS = intPreferencesKey("last_timed_length_s")
        val batteryAsked = booleanPreferencesKey("battery_optimisation_asked")
        val samsungTipShown = booleanPreferencesKey("samsung_never_sleeping_tip_shown")
        val thresholds = stringPreferencesKey("quality_thresholds_json")
        val rates = stringPreferencesKey("rate_settings_json")
        val lastLowPower = booleanPreferencesKey("record_low_power_default")
        val debugLog = booleanPreferencesKey("debug_log")
        val trackMode = stringPreferencesKey("track_mode")
        fun cellOffset(slot: Int) = intPreferencesKey("cell_display_offset_db_slot_$slot")
    }

    /** Edited quality thresholds as [com.rfwalker.core.quality.ThresholdSet] JSON; null = all defaults. */
    override val thresholdsJson: Flow<String?> = context.dataStore.data.map { it[Keys.thresholds] }
    override suspend fun setThresholdsJson(json: String) { context.dataStore.edit { it[Keys.thresholds] = json } }

    /** Link rates (Settings > Rates & sources); garbage gives the defaults, values are kept inside floor..max. */
    override val rateSettings: Flow<RateSettings> = context.dataStore.data.map { RateSettings.parse(it[Keys.rates]) }
    suspend fun setRateSettings(r: RateSettings) { context.dataStore.edit { it[Keys.rates] = r.coerced().toJson() } }

    /** Track smoothing last picked; missing or unknown = Fast. */
    override val trackMode: Flow<TrackMode> = context.dataStore.data.map { prefs ->
        TrackMode.entries.firstOrNull { it.name == prefs[Keys.trackMode] } ?: TrackMode.FAST
    }
    override suspend fun setTrackMode(mode: TrackMode) { context.dataStore.edit { it[Keys.trackMode] = mode.name } }

    /** Low-power choice of the last recording (and the Record screen default set in Settings); first time off. */
    val lastLowPower: Flow<Boolean> = context.dataStore.data.map { it[Keys.lastLowPower] ?: false }
    suspend fun setLastLowPower(on: Boolean) { context.dataStore.edit { it[Keys.lastLowPower] = on } }

    /** Off by default: latitude/longitude are never saved with recordings unless the owner turns this on. */
    val storeGnssPosition: Flow<Boolean> = context.dataStore.data.map { it[Keys.storeGnssPosition] ?: false }
    suspend fun setStoreGnssPosition(on: Boolean) { context.dataStore.edit { it[Keys.storeGnssPosition] = on } }

    /** Sources picked for the last recording (build 18 pre-check); first time all four. Unknown names are skipped. */
    val lastSessionSources: Flow<Set<SourceId>> = context.dataStore.data.map { prefs ->
        prefs[Keys.lastSessionSources]?.mapNotNull { n -> SourceId.entries.firstOrNull { it.name == n } }?.toSet()
            ?: DEFAULT_SESSION_SOURCES
    }
    suspend fun setLastSessionSources(sources: Set<SourceId>) {
        context.dataStore.edit { it[Keys.lastSessionSources] = sources.map { s -> s.name }.toSet() }
    }

    /** Length of the last TIMED session, first time 30 s, always within 10..120 s. */
    val lastTimedLengthS: Flow<Int> = context.dataStore.data.map {
        coerceTimedLengthS(it[Keys.lastTimedLengthS] ?: TIMED_LENGTH_DEFAULT_S)
    }
    suspend fun setLastTimedLengthS(s: Int) { context.dataStore.edit { it[Keys.lastTimedLengthS] = coerceTimedLengthS(s) } }

    /** The battery-optimisation dialog was shown once (first recording, build 18); never asked again. */
    val batteryAsked: Flow<Boolean> = context.dataStore.data.map { it[Keys.batteryAsked] ?: false }
    suspend fun setBatteryAsked(asked: Boolean) { context.dataStore.edit { it[Keys.batteryAsked] = asked } }

    /** The Samsung "Never sleeping apps" tip was shown and dismissed with OK. */
    val samsungTipShown: Flow<Boolean> = context.dataStore.data.map { it[Keys.samsungTipShown] ?: false }
    suspend fun setSamsungTipShown(shown: Boolean) { context.dataStore.edit { it[Keys.samsungTipShown] = shown } }

    /** Settings > Diagnostics "Keep a debug log"; missing = build-type default (release off, debug on). */
    val debugLog: Flow<Boolean> = context.dataStore.data.map { it[Keys.debugLog] ?: BuildConfig.DEBUG }
    suspend fun setDebugLog(on: Boolean) { context.dataStore.edit { it[Keys.debugLog] = on } }

    /** Defaults to OFF: real sources are used unless the owner turns demo on. */
    val demoMode: Flow<Boolean> = context.dataStore.data.map { it[Keys.demoMode] ?: false }

    /** Dark by default, as the UI spec requires. An unknown stored value falls back to dark. */
    val theme: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        prefs[Keys.theme]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.DARK
    }

    val keepScreenOn: Flow<Boolean> = context.dataStore.data.map { it[Keys.keepScreenOn] ?: false }

    /**
     * Optional per-SIM-slot display offset in dB for the Cellular tab, default 0 (off). It only shifts what that tab
     * shows, always labelled "adjusted"; raw dumps and stored readings are never changed.
     */
    val cellOffsetsDb: Flow<Map<Int, Int>> = context.dataStore.data.map { prefs ->
        (0 until CELL_SLOTS).associateWith { prefs[Keys.cellOffset(it)] ?: 0 }
    }

    suspend fun setCellOffsetDb(slot: Int, db: Int) {
        require(slot in 0 until CELL_SLOTS) { "slot out of range" }
        context.dataStore.edit { it[Keys.cellOffset(slot)] = db.coerceIn(-MAX_OFFSET_DB, MAX_OFFSET_DB) }
    }

    /** SSIDs the user starred. They are survey targets (Phase 4) and are left out of the channel recommendation ("mine"). */
    val watchedSsids: Flow<Set<String>> = context.dataStore.data.map { it[Keys.watchedSsids] ?: emptySet() }

    suspend fun setSsidWatched(ssid: String, watched: Boolean) {
        context.dataStore.edit { prefs ->
            val now = prefs[Keys.watchedSsids] ?: emptySet()
            prefs[Keys.watchedSsids] = if (watched) now + ssid else now - ssid
        }
    }

    /**
     * Starred BLE devices, address (upper case) → name when starred (display only). They are survey targets and, while
     * recording with the screen off or in low power, the only devices the BLE scan looks for (build 20).
     */
    val starredBle: Flow<Map<String, String?>> = context.dataStore.data.map { BleStars.decode(it[Keys.starredBle] ?: emptySet()) }

    /** Every starred device with its name and address kind as seen when starred, for Settings > Watched & starred. */
    val starredList: Flow<List<StarredBle>> = context.dataStore.data.map { BleStars.decodeAll(it[Keys.starredBle] ?: emptySet()) }

    suspend fun setStarred(address: String, name: String?, kind: BleAddressKind?, starred: Boolean) {
        context.dataStore.edit { prefs ->
            val rest = BleStars.without(prefs[Keys.starredBle] ?: emptySet(), address)
            prefs[Keys.starredBle] = if (starred) rest + BleStars.encode(address, name, kind) else rest
        }
    }

    /** Last finding of the Wi-Fi throttle detection (not a user setting). False until detected. */
    val wifiThrottlingOff: Flow<Boolean> = context.dataStore.data.map { it[Keys.wifiThrottlingOff] ?: false }

    suspend fun setWifiThrottlingOff(off: Boolean) { context.dataStore.edit { it[Keys.wifiThrottlingOff] = off } }

    /** READ_PHONE_NUMBERS is asked once, the first time a SIM chip opens (owner decision 2026-11-05). */
    val phoneNumberAsked: Flow<Boolean> = context.dataStore.data.map { it[Keys.phoneNumberAsked] ?: false }
    suspend fun setPhoneNumberAsked(asked: Boolean) { context.dataStore.edit { it[Keys.phoneNumberAsked] = asked } }

    suspend fun setDemoMode(enabled: Boolean) { context.dataStore.edit { it[Keys.demoMode] = enabled } }
    suspend fun setTheme(mode: ThemeMode) { context.dataStore.edit { it[Keys.theme] = mode.name } }
    suspend fun setKeepScreenOn(enabled: Boolean) { context.dataStore.edit { it[Keys.keepScreenOn] = enabled } }
}
