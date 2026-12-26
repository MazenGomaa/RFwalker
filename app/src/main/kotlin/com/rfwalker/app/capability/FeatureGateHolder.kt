package com.rfwalker.app.capability

import android.app.Activity
import android.content.Intent
import com.rfwalker.core.capability.CapabilityReport
import com.rfwalker.core.capability.CapabilityRules
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.FeatureGate
import com.rfwalker.core.capability.Override
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The capability gate for this app run. Built once from the store (a blocking read of one small DataStore file), so
 * overrides and new checks saved later apply only after a restart. The single exception: the first-run check, which
 * applies when the owner taps Continue ([finishFirstRun]).
 */
@Singleton
class FeatureGateHolder @Inject constructor(private val store: CapabilityStore) {
    val startup: StoredCapabilities = runBlocking { store.load() }

    private val _gate = MutableStateFlow(savedGate(startup.report, startup.overrides))
    val gate: StateFlow<FeatureGate> = _gate.asStateFlow()

    /** What [gate] was built from: [startup], or the first-run report once [finishFirstRun] applied it. */
    private val _applied = MutableStateFlow(startup)
    val applied: StateFlow<StoredCapabilities> = _applied.asStateFlow()

    private val _firstRunDone = MutableStateFlow(startup.firstRunDone)
    val firstRunDone: StateFlow<Boolean> = _firstRunDone.asStateFlow()

    /** Saves [r] and the first-run flag, then switches this run's gate to it. Ignored once the first run is done. */
    suspend fun finishFirstRun(r: CapabilityReport) {
        if (_firstRunDone.value) return
        store.saveReport(r)
        store.setFirstRunDone()
        _applied.value = startup.copy(report = r, reportInvalid = false, firstRunDone = true)
        _gate.value = savedGate(r, startup.overrides)
        _firstRunDone.value = true
    }
}

/** The gate a restart would build from [report] and [overrides] (no report: every feature on). */
fun savedGate(report: CapabilityReport?, overrides: Map<Feature, Override>): FeatureGate =
    FeatureGate(report?.let { CapabilityRules.decide(it.answers) } ?: FeatureGate.ALL_ON.decisions, overrides)

/**
 * True when restarting would turn some feature on or off: a new check or an override that changes nothing in this run
 * (e.g. forcing on a feature that is already on) asks for no restart.
 */
fun pendingRestart(running: FeatureGate, saved: FeatureGate): Boolean =
    Feature.entries.any { running.isOn(it) != saved.isOn(it) }

/** Relaunches the app in a new process, so the gate is rebuilt from the store. */
object AppRestarter {
    fun restart(activity: Activity) {
        val component = activity.packageManager.getLaunchIntentForPackage(activity.packageName)?.component
            ?: activity.componentName
        activity.startActivity(Intent.makeRestartActivityTask(component))
        Runtime.getRuntime().exit(0)
    }
}
