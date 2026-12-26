package com.rfwalker.app.ui.capability

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rfwalker.app.capability.CapabilityEnv
import com.rfwalker.app.capability.CapabilityProbe
import com.rfwalker.app.capability.CapabilityStore
import com.rfwalker.app.capability.FeatureGateHolder
import com.rfwalker.app.capability.savedGate
import com.rfwalker.core.capability.Area
import com.rfwalker.core.capability.CapabilityReport
import com.rfwalker.core.capability.CapabilityRules
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.FeatureGate
import com.rfwalker.core.capability.Override
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** [cut] / [notChecked] are what [report] would give with no overrides (the first-run Results page). */
data class CheckProgress(
    val running: Boolean = false,
    val done: Set<Area> = emptySet(),
    val report: CapabilityReport? = null,
    val cut: List<Feature> = emptyList(),
    val notChecked: List<Feature> = emptyList(),
    val gate: FeatureGate? = null,
)

/** The stored check and overrides; [gate] is what the next app start will run with. */
data class SavedCapabilities(val report: CapabilityReport?, val overrides: Map<Feature, Override>) {
    val gate: FeatureGate = savedGate(report, overrides)
}

/** First-run check and Settings > Phone capabilities. */
@HiltViewModel
class CapabilityViewModel @Inject constructor(
    val holder: FeatureGateHolder,
    private val probe: CapabilityProbe,
    private val store: CapabilityStore,
    private val env: CapabilityEnv,
) : ViewModel() {
    private val _progress = MutableStateFlow(CheckProgress())
    val progress: StateFlow<CheckProgress> = _progress.asStateFlow()

    val environment: CapabilityEnv get() = env

    /**
     * Runs the probe; does not change the running gate. Ignored while a check runs. With [save] (Settings) the result
     * replaces the stored check, keeping its Bluetooth answers where this one only says "Bluetooth was off" (F22-4).
     */
    fun runCheck(save: Boolean = false) {
        if (_progress.value.running) return
        _progress.value = CheckProgress(running = true)
        viewModelScope.launch {
            val answers = probe.run { area -> _progress.update { it.copy(done = it.done + area) } }
            val fresh = CapabilityReport(CapabilityReport.SCHEMA, env.wallMs(), env.appVersion, env.sdkInt, env.model, answers)
            val report = if (save) fresh.keepingBluetoothAnswersFrom(store.report.first()) else fresh
            val gate = FeatureGate(CapabilityRules.decide(report.answers), emptyMap())
            if (save) store.saveReport(report)
            _progress.update {
                it.copy(
                    running = false, report = report, gate = gate, cut = gate.cut(),
                    notChecked = Feature.entries.filter { f -> gate.decisions[f]?.supported == null },
                )
            }
        }
    }

    /** What a restart would apply (Settings > Phone capabilities shows this, not the running gate). */
    val saved: StateFlow<SavedCapabilities?> = combine(store.report, store.overrides, ::SavedCapabilities)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setOverride(f: Feature, o: Override) {
        viewModelScope.launch { store.setOverride(f, o) }
    }

    /** Continue on the last first-run page. Needs a finished check. */
    fun finishFirstRun() {
        val r = _progress.value.report ?: return
        viewModelScope.launch { holder.finishFirstRun(r) }
    }
}
