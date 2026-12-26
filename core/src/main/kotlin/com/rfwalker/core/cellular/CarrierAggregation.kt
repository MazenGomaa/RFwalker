package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.model.SimCellReading

/**
 * Carrier aggregation as far as the public SDK shows it (build 10, plan decision 3). Derived, never stored.
 *
 * Sources, each recorded as [Evidence]:
 * - `TelephonyDisplayInfo` override LTE_CA or LTE_ADVANCED_PRO ([Evidence.OVERRIDE]);
 * - a cell with `getCellConnectionStatus() == SECONDARY_SERVING` of the same RAT as the primary
 *   ([Evidence.SECONDARY_CELL]); an NR secondary under an LTE primary is the 5G NSA leg, not CA;
 * - 2+ entries in `ServiceState.getCellBandwidths()` ([Evidence.BANDWIDTHS]), except in 5G NSA, where the list
 *   may hold the NR carrier too.
 *
 * Components: the primary (connection status PRIMARY, else the first registered cell) then the same-RAT secondaries
 * in platform order. Pairing rule: `getCellBandwidths()` is primary first, so bandwidths are paired with components
 * by position only when not in NSA, the counts are equal and there is exactly one primary. Otherwise each component
 * keeps the bandwidth its own identity reports (often none) and the list is shown separately, never guessed.
 */
object CarrierAggregation {
    enum class Evidence { OVERRIDE, SECONDARY_CELL, BANDWIDTHS }
    enum class Role { PRIMARY, SECONDARY }

    data class Component(
        val role: Role,
        val rat: Rat,
        val channel: Int?,
        val band: Int?,
        val pci: Int?,
        val bandwidthKhz: Int?,
    )

    data class View(
        val components: List<Component>,
        /** `getCellBandwidths()` values that could not be paired with a cell. */
        val unpairedBandwidthsKhz: List<Int>,
        val totalBandwidthKhz: Int?,
        val evidence: Set<Evidence>,
    ) {
        val isCa: Boolean get() = evidence.isNotEmpty()
    }

    fun view(cells: List<CellObservation>, service: ServiceInfo?, override: DisplayOverride): View {
        val nsa = override == DisplayOverride.NR_NSA || override == DisplayOverride.NR_ADVANCED
        val bandwidths = service?.cellBandwidthsKhz.orEmpty()
        val primary = cells.firstOrNull { it.connectionStatus == SignalExtras.CONNECTION_PRIMARY }
            ?: cells.firstOrNull { it.isRegistered }
        val secondaries = if (primary == null) emptyList() else cells.filter {
            it !== primary && it.connectionStatus == SignalExtras.CONNECTION_SECONDARY && it.identity.rat == primary.identity.rat
        }
        val serving = listOfNotNull(primary) + secondaries

        val evidence = buildSet {
            if (override == DisplayOverride.LTE_CA || override == DisplayOverride.LTE_ADVANCED_PRO) add(Evidence.OVERRIDE)
            if (secondaries.isNotEmpty()) add(Evidence.SECONDARY_CELL)
            if (!nsa && bandwidths.size >= 2) add(Evidence.BANDWIDTHS)
        }

        val pair = !nsa && serving.isNotEmpty() && bandwidths.size == serving.size
        val components = serving.mapIndexed { i, c ->
            Component(
                role = if (i == 0) Role.PRIMARY else Role.SECONDARY,
                rat = c.identity.rat,
                channel = c.identity.channel,
                band = bandOf(c),
                pci = c.identity.pci,
                bandwidthKhz = if (pair) bandwidths[i] else c.identity.bandwidthKhz,
            )
        }
        val own = components.mapNotNull { it.bandwidthKhz }
        val total = when {
            !nsa && bandwidths.isNotEmpty() -> bandwidths.sum()
            components.isNotEmpty() && own.size == components.size -> own.sum()
            else -> null
        }
        return View(components, if (pair) emptyList() else bandwidths, total, evidence)
    }

    private fun bandOf(c: CellObservation): Int? {
        c.identity.bands.firstOrNull()?.let { return it }
        val ch = c.identity.channel ?: return null
        return when (c.identity.rat) {
            Rat.LTE -> Earfcn.lookup(ch)?.band
            Rat.NR -> NrArfcn.bandCandidates(ch).singleOrNull()
            else -> null
        }
    }
}

/** Carrier aggregation view of this SIM's cells, service state and override. */
fun SimCellReading.carrierAggregation(): CarrierAggregation.View =
    CarrierAggregation.view(cells, service, displayOverride)
