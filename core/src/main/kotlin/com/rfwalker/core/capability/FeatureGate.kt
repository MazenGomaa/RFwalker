package com.rfwalker.core.capability

/** The owner's choice per feature in Settings > Phone capabilities. AUTO follows the check. */
enum class Override { AUTO, ON, OFF }

/** NOT_CHECKED = the check could not answer; the feature is on. NEEDS_PARENT = forced or supported, but its parent is off. */
enum class FeatureState { ON, NOT_CHECKED, CUT, FORCED_ON, FORCED_OFF, NEEDS_PARENT }

/**
 * Decides which features are on for this app run. Built once per process from the stored check and overrides, so an
 * override takes effect only after a restart (design 2026-12-02). Demo mode turns every feature on ([withDemo]).
 */
class FeatureGate(
    val decisions: Map<Feature, Decision>,
    val overrides: Map<Feature, Override>,
    private val demo: Boolean = false,
) {
    private val own: Map<Feature, FeatureState> = Feature.entries.associateWith { f ->
        val d = decisions[f]
        when (overrides[f] ?: Override.AUTO) {
            Override.ON -> FeatureState.FORCED_ON
            Override.OFF -> FeatureState.FORCED_OFF
            Override.AUTO -> when (d?.supported) {
                true -> FeatureState.ON
                false -> FeatureState.CUT
                null -> FeatureState.NOT_CHECKED
            }
        }
    }

    private fun ownOn(s: FeatureState) = s == FeatureState.ON || s == FeatureState.NOT_CHECKED || s == FeatureState.FORCED_ON

    fun state(f: Feature): FeatureState {
        if (demo) return FeatureState.ON
        val s = own.getValue(f)
        if (!ownOn(s)) return s
        val p = f.parent
        return if (p != null && !isOn(p)) FeatureState.NEEDS_PARENT else s
    }

    fun isOn(f: Feature): Boolean = ownOn(state(f))

    /** One line for the UI. */
    fun why(f: Feature): String {
        if (demo) return "Demo mode: nothing is cut"
        val base = decisions[f]?.reason ?: "No check stored"
        return when (state(f)) {
            FeatureState.NEEDS_PARENT -> "needs ${f.parent?.title} · $base"
            FeatureState.FORCED_ON -> "forced on in Settings · $base"
            FeatureState.FORCED_OFF -> "turned off in Settings · $base"
            else -> base
        }
    }

    /** Features that are off on this run, INFO features excluded (they never cut anything). */
    fun cut(): List<Feature> = Feature.entries.filter { it.kind != FeatureKind.INFO && !isOn(it) }

    fun withDemo(demo: Boolean): FeatureGate = if (demo == this.demo) this else FeatureGate(decisions, overrides, demo)

    companion object {
        /** No valid check stored: every feature on. */
        val ALL_ON: FeatureGate = FeatureGate(CapabilityRules.decide(emptyMap()).mapValues {
            Decision(null, "No check stored", it.value.keys)
        }, emptyMap())
    }
}
