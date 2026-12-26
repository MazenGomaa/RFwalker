package com.rfwalker.core.survey

import com.rfwalker.core.cellular.CellEvent
import com.rfwalker.core.cellular.CellEvents
import com.rfwalker.core.cellular.DataStateEvents
import com.rfwalker.core.cellular.Mode
import com.rfwalker.core.cellular.SimState
import com.rfwalker.core.cellular.carrierAggregation
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.SimCellReading

/** One row for the `event` table: [type] from [EventType], [detailJson] a small JSON object. */
data class SessionEvent(val type: String, val detailJson: String)

/** `event.type` values (stored text, keep stable). */
object EventType {
    const val HANDOVER = "handover"
    const val MODE_CHANGE = "mode_change"
    const val SERVICE_LOST = "service_lost"
    const val SERVICE_REGAINED = "service_regained"
    const val SIM_ADDED = "sim_added"
    const val SIM_REMOVED = "sim_removed"
    const val DATA = "data"
    const val PAUSE = "pause"
    const val RESUME = "resume"
    const val SOURCE_STATUS = "source_status"
    const val RATE_CHANGE = "rate_change"
    const val INTERRUPTED = "interrupted"
    /** The BLE scan filter changed (screen off / low power with starred devices), detail {"addresses":N|null}. */
    const val BLE_FILTER = "ble_filter"
}

/**
 * Event states of the SIMs in [ready] (subscription IDs) that have a known service state. Shared by the cellular
 * source's debug log and the recorder, so both see the same events.
 */
fun simStatesOf(readings: List<SimCellReading>, ready: Set<Int>): Map<Int, SimState> =
    readings.filter { it.service != null && it.subscriptionId in ready }.associate { r ->
        r.subscriptionId to SimState(
            subscriptionId = r.subscriptionId,
            inService = r.service!!.inService,
            mode = Mode.label(r.cells, r.displayOverride, r.carrierAggregation()),
            serving = r.cells.filter { it.isRegistered }.associate { it.identity.rat to it.identity },
        )
    }

/**
 * Turns successive cellular batches into session events. The first batch only sets the baseline (start-up is not a
 * change); a SIM joins once its service state is known. `sim` in the detail is the physical slot index + 1, never the
 * subscription ID.
 */
class CellularEventTracker {
    private var started = false
    private var previous: Map<Int, SimState> = emptyMap()
    private val slotBySub = HashMap<Int, Int>()
    private val dataBySub = HashMap<Int, DataInfo?>()
    /** SIMs seen in this session, and SIMs that have had a mode: a first appearance or first mode is start-up. */
    private val seen = HashSet<Int>()
    private val hadMode = HashSet<Int>()

    fun next(readings: List<SimCellReading>): List<SessionEvent> {
        readings.forEach { slotBySub[it.subscriptionId] = it.slotIndex }
        val states = simStatesOf(readings, readings.filter { it.service != null }.map { it.subscriptionId }.toSet())
        val out = ArrayList<SessionEvent>()
        if (started) {
            CellEvents.diff(previous, states).forEach { e ->
                val startUp = when (e) {
                    is CellEvent.SimAdded -> e.subscriptionId !in seen
                    is CellEvent.ModeChange -> e.from == null && e.subscriptionId !in hadMode
                    else -> false
                }
                if (!startUp) out += toEvent(e)
            }
            for (r in readings) {
                val old = dataBySub[r.subscriptionId]
                val new = r.data ?: continue
                for (line in DataStateEvents.diff(r.subscriptionId, old, new)) {
                    out += SessionEvent(EventType.DATA, JsonText.obj("sim" to simOf(r.subscriptionId), "text" to line))
                }
            }
        }
        readings.forEach { dataBySub[it.subscriptionId] = it.data }
        seen += states.keys
        states.values.filter { it.mode != null }.forEach { hadMode += it.subscriptionId }
        previous = states
        started = true
        return out
    }

    private fun simOf(subId: Int): Int? = slotBySub[subId]?.let { it + 1 }

    private fun toEvent(e: CellEvent): SessionEvent {
        val sim = "sim" to simOf(e.subscriptionId)
        return when (e) {
            is CellEvent.SimAdded -> SessionEvent(EventType.SIM_ADDED, JsonText.obj(sim))
            is CellEvent.SimRemoved -> SessionEvent(EventType.SIM_REMOVED, JsonText.obj(sim))
            is CellEvent.ServiceLost -> SessionEvent(EventType.SERVICE_LOST, JsonText.obj(sim))
            is CellEvent.ServiceRegained -> SessionEvent(EventType.SERVICE_REGAINED, JsonText.obj(sim))
            is CellEvent.ModeChange ->
                SessionEvent(EventType.MODE_CHANGE, JsonText.obj(sim, "from" to e.from?.text, "to" to e.to?.text))
            is CellEvent.Handover -> SessionEvent(
                EventType.HANDOVER,
                JsonText.obj(
                    sim, "rat" to e.rat.name,
                    "fromPci" to e.from.pci, "fromChannel" to e.from.channel, "fromCellId" to e.from.cellId,
                    "toPci" to e.to.pci, "toChannel" to e.to.channel, "toCellId" to e.to.cellId,
                ),
            )
        }
    }
}
