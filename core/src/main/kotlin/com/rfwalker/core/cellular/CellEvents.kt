package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.Rat

/** The few facts needed to detect events, taken from one SIM at one moment. */
data class SimState(
    val subscriptionId: Int,
    val inService: Boolean,
    val mode: ModeLabel?,
    /** Registered (serving) cell per RAT. */
    val serving: Map<Rat, CellIdentity>,
)

sealed interface CellEvent {
    val subscriptionId: Int

    data class SimAdded(override val subscriptionId: Int) : CellEvent
    data class SimRemoved(override val subscriptionId: Int) : CellEvent
    data class ServiceLost(override val subscriptionId: Int) : CellEvent
    data class ServiceRegained(override val subscriptionId: Int) : CellEvent

    /** Serving cell changed within one RAT (old and new PCI, channel and cell ID are in the identities). */
    data class Handover(
        override val subscriptionId: Int,
        val rat: Rat,
        val from: CellIdentity,
        val to: CellIdentity,
    ) : CellEvent

    /** Mode changed, including 5G NSA gained or lost (4G <-> 5G NSA). */
    data class ModeChange(override val subscriptionId: Int, val from: ModeLabel?, val to: ModeLabel?) : CellEvent
}

object CellEvents {
    /** Fields that make a cell "the same cell". Bandwidth and bands can fluctuate without a handover. */
    private fun key(c: CellIdentity) = listOf(c.rat, c.mcc, c.mnc, c.areaCode, c.cellId, c.pci, c.channel)

    /** Differences between two consecutive states, keyed by subscription ID. Order: by subscription ID. */
    fun diff(prev: Map<Int, SimState>, next: Map<Int, SimState>): List<CellEvent> {
        val out = mutableListOf<CellEvent>()
        for (id in (prev.keys + next.keys).toSortedSet()) {
            val a = prev[id]
            val b = next[id]
            when {
                a == null && b != null -> out.add(CellEvent.SimAdded(id))
                a != null && b == null -> out.add(CellEvent.SimRemoved(id))
                a != null && b != null -> {
                    if (a.inService && !b.inService) out.add(CellEvent.ServiceLost(id))
                    if (!a.inService && b.inService) out.add(CellEvent.ServiceRegained(id))
                    if (a.mode != b.mode) out.add(CellEvent.ModeChange(id, a.mode, b.mode))
                    for (rat in Rat.entries) {
                        val from = a.serving[rat]
                        val to = b.serving[rat]
                        if (from != null && to != null && key(from) != key(to)) out.add(CellEvent.Handover(id, rat, from, to))
                    }
                }
            }
        }
        return out
    }
}
