package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.Plmn
import com.rfwalker.core.model.Rat

/** What one SIM's `TelephonyManager` delivered. [plmn] is the SIM's own operator (from the subscription). */
data class SimInput(val subscriptionId: Int, val plmn: Plmn?, val cells: List<CellObservation>)

data class AssignmentResult(
    val bySubscription: Map<Int, List<CellObservation>>,
    val unassigned: List<CellObservation>,
    /** True when two SIMs share the same PLMN and the origin fallback was needed. Report once, not per update. */
    val samePlmnAmbiguity: Boolean,
)

/**
 * Decides which SIM each cell belongs to (03-cellular.md). A per-SIM manager may return the cells of both modems,
 * so a cell can show up in several lists. Duplicates are merged by identity, keeping the freshest measurement.
 *
 * - Registered cell: the SIM whose PLMN matches. If several SIMs share that PLMN, fall back to the SIM whose list
 *   delivered it, but only when exactly one list did; otherwise unassigned.
 * - Neighbor cell: the SIM whose list delivered it, but only if that list looks like one modem's (see [looksLikeOneModem]).
 *
 * Deviation from the spec text ("exactly one registered cell"): in 5G NSA one modem legitimately registers an LTE
 * anchor and an NR cell at once, so the test is "at least one, and at most one per RAT". Logged in 13-open-questions.md.
 */
object SimAssignment {
    fun assign(inputs: List<SimInput>): AssignmentResult {
        class Merged(val obs: CellObservation, val registered: Boolean, val origins: List<Int>)

        val merged = LinkedHashMap<CellIdentity, Merged>()
        for (input in inputs) for (c in input.cells) {
            val prev = merged[c.identity]
            merged[c.identity] = if (prev == null) {
                Merged(c, c.isRegistered, listOf(input.subscriptionId))
            } else {
                val fresher = (c.measuredElapsedNs ?: Long.MIN_VALUE) > (prev.obs.measuredElapsedNs ?: Long.MIN_VALUE)
                Merged(
                    if (fresher) c else prev.obs,
                    prev.registered || c.isRegistered,
                    (prev.origins + input.subscriptionId).distinct(),
                )
            }
        }

        val oneModem = inputs.filter { looksLikeOneModem(it) }.map { it.subscriptionId }.toSet()
        val bySub = LinkedHashMap<Int, MutableList<CellObservation>>().also { m -> inputs.forEach { m[it.subscriptionId] = mutableListOf() } }
        val unassigned = mutableListOf<CellObservation>()
        var ambiguous = false

        for (m in merged.values) {
            val obs = m.obs.copy(isRegistered = m.registered)
            val owner: Int? = if (m.registered) {
                val plmn = m.obs.identity.plmn
                val matches = if (plmn == null) emptyList() else inputs.filter { it.plmn == plmn }.map { it.subscriptionId }
                when {
                    matches.size == 1 -> matches.single()
                    matches.size > 1 -> {
                        ambiguous = true
                        m.origins.filter { it in matches }.singleOrNull()
                    }
                    else -> m.origins.singleOrNull()
                }
            } else {
                m.origins.filter { it in oneModem }.singleOrNull()
            }
            if (owner == null) unassigned.add(obs) else bySub.getValue(owner).add(obs)
        }
        return AssignmentResult(bySub, unassigned, ambiguous)
    }

    /** At least one registered cell, and no RAT with two different registered cells. */
    fun looksLikeOneModem(input: SimInput): Boolean {
        val registered = input.cells.filter { it.isRegistered }.map { it.identity }.distinct()
        if (registered.isEmpty()) return false
        return Rat.entries.all { rat -> registered.count { it.rat == rat } <= 1 }
    }
}
