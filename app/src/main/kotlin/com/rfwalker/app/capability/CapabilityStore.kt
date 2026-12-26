package com.rfwalker.app.capability

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rfwalker.core.capability.CapabilityReport
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.Override
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** What the running gate was built from. [reportInvalid] = something was stored but could not be read. */
data class StoredCapabilities(
    val report: CapabilityReport?,
    val reportInvalid: Boolean,
    val overrides: Map<Feature, Override>,
    val firstRunDone: Boolean,
)

interface CapabilityStore {
    suspend fun load(): StoredCapabilities
    suspend fun saveReport(r: CapabilityReport)
    /** [Override.AUTO] removes the entry. */
    suspend fun setOverride(f: Feature, o: Override)
    suspend fun setFirstRunDone()
    val overrides: Flow<Map<Feature, Override>>
    val report: Flow<CapabilityReport?>
}

const val CAPABILITIES_FILE = "capabilities"

private val Context.capabilityStore: DataStore<Preferences> by preferencesDataStore(name = CAPABILITIES_FILE)

/** Own DataStore file, so the startup read stays small. Keys: report_json, overrides ("id=ON|OFF"), first_run_done. */
@Singleton
class DataStoreCapabilityStore @Inject constructor(@ApplicationContext private val context: Context) : CapabilityStore {
    private object Keys {
        val report = stringPreferencesKey("report_json")
        val overrides = stringSetPreferencesKey("overrides")
        val firstRunDone = booleanPreferencesKey("first_run_done")
    }

    private val data get() = context.capabilityStore.data

    override suspend fun load(): StoredCapabilities {
        val p = data.first()
        val json = p[Keys.report]
        val report = json?.let { CapabilityReport.parse(it) }
        return StoredCapabilities(report, json != null && report == null, decode(p[Keys.overrides]), p[Keys.firstRunDone] ?: false)
    }

    override suspend fun saveReport(r: CapabilityReport) { context.capabilityStore.edit { it[Keys.report] = r.toJson() } }

    override suspend fun setOverride(f: Feature, o: Override) {
        context.capabilityStore.edit { p ->
            val rest = decode(p[Keys.overrides]) - f
            p[Keys.overrides] = encode(if (o == Override.AUTO) rest else rest + (f to o))
        }
    }

    override suspend fun setFirstRunDone() { context.capabilityStore.edit { it[Keys.firstRunDone] = true } }

    override val overrides: Flow<Map<Feature, Override>> = data.map { decode(it[Keys.overrides]) }
    override val report: Flow<CapabilityReport?> = data.map { p -> p[Keys.report]?.let { CapabilityReport.parse(it) } }

    companion object {
        /** Unknown feature ids and values are dropped. */
        fun decode(set: Set<String>?): Map<Feature, Override> = set.orEmpty().mapNotNull { e ->
            val (id, v) = e.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            val f = Feature.byId(id) ?: return@mapNotNull null
            val o = when (v) { "ON" -> Override.ON; "OFF" -> Override.OFF; else -> return@mapNotNull null }
            f to o
        }.toMap()

        fun encode(m: Map<Feature, Override>): Set<String> =
            m.filterValues { it != Override.AUTO }.map { (f, o) -> "${f.id}=${o.name}" }.toSet()
    }
}
