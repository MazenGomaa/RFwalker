package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading

/**
 * What to show big on a SIM card. [identity] is null when the values come only from `SignalStrength`
 * (5G NSA, where the NR leg often has no `CellInfoNr`); [fromSignalStrength] says so.
 */
data class Headline(val rat: Rat, val identity: CellIdentity?, val signal: CellSignal, val fromSignalStrength: Boolean)

/** Which cell the Details section describes. [isLteAnchor] is true in 5G NSA, where the big value is the NR leg without identity. */
data class DetailsTarget(val identity: CellIdentity, val isLteAnchor: Boolean)

/** The headline cell when it has an identity; in NSA the registered LTE anchor; otherwise null (no Details). */
fun SimCellReading.detailsTarget(): DetailsTarget? {
    val h = headline() ?: return null
    h.identity?.let { return DetailsTarget(it, false) }
    val anchor = cells.firstOrNull { it.isRegistered && it.identity.rat == Rat.LTE } ?: return null
    return DetailsTarget(anchor.identity, true)
}

private val RAT_ORDER = listOf(Rat.NR, Rat.LTE, Rat.UMTS, Rat.GSM)

fun SimCellReading.headline(): Headline? {
    val registered = cells.filter { it.isRegistered }
    val nr = registered.firstOrNull { it.identity.rat == Rat.NR }
    if (nr != null) return Headline(Rat.NR, nr.identity, nr.signal, false)
    val nsa = displayOverride == DisplayOverride.NR_NSA || displayOverride == DisplayOverride.NR_ADVANCED
    val ss = nrSignalStrength
    if (nsa && ss != null && Metrics.primary(Rat.NR, ss) != null) return Headline(Rat.NR, null, ss, true)
    for (rat in RAT_ORDER) {
        val c = registered.firstOrNull { it.identity.rat == rat } ?: continue
        return Headline(rat, c.identity, c.signal, false)
    }
    return null
}
