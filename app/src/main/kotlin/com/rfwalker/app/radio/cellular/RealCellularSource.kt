package com.rfwalker.app.radio.cellular

import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.cellular.CellEvent
import com.rfwalker.core.cellular.CellEvents
import com.rfwalker.core.cellular.SimAssignment
import com.rfwalker.core.cellular.SimInput
import com.rfwalker.core.cellular.SimState
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.DataEvent
import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.withEvent
import com.rfwalker.core.cellular.DataStateEvents
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.source.BaseRadioSource
import com.rfwalker.core.survey.simStatesOf
import com.rfwalker.core.source.DisabledReason
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Real cellular source (03-cellular.md). One reading per physical SIM per update.
 *
 * - Subscriptions: every active, non-embedded subscription. eSIM profiles are ignored.
 * - Per SIM: TelephonyCallback (cell list, signal strength, display info, service state) plus a timed
 *   `requestCellInfoUpdate` every [refreshIntervalMs]. No request is sent while one is still pending, and never
 *   faster than the interval.
 * - All callbacks go into one channel and are handled by one coroutine, so state needs no locks.
 */
class RealCellularSource(
    private val gateway: TelephonyGateway,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    /** Read on every tick, so a low-power switch takes effect at the next tick. */
    private val refreshIntervalMs: () -> Long = { 2_000L },
    private val log: (String) -> Unit = {},
) : BaseRadioSource<SimCellReading>(SourceId.CELLULAR) {

    private companion object {
        const val SUMMARY_EVERY_NS = 30_000_000_000L
    }

    private sealed interface Msg {
        data object SubscriptionsChanged : Msg
        data object Tick : Msg
        data class CellInfo(val subId: Int, val cells: List<CellObservation>?, val fromRequest: Boolean) : Msg
        data class Signal(val subId: Int, val legs: List<CellSignalLeg>, val timestampMillis: Long?, val raw: String?) : Msg
        data class Display(val subId: Int, val override: DisplayOverride, val networkType: Int?) : Msg
        data class Service(val subId: Int, val service: ServiceInfo) : Msg
        data class Data(val subId: Int, val event: DataEvent) : Msg
    }

    private class Sim(val info: SimInfo, val handle: AutoCloseable?) {
        var cells: List<CellObservation> = emptyList()
        var legs: List<CellSignalLeg> = emptyList()
        var signalTimestampMillis: Long? = null
        var rawSignal: String? = null
        var override = DisplayOverride.NONE
        var displayNetworkType: Int? = null
        var service: ServiceInfo? = null
        var data: DataInfo? = null
        var requestedAtNs: Long? = null
        var lastMeasuredNs: Long? = null
        var gotCellInfo = false
        var freshCount = 0
        var requestCount = 0
        val freshAtNs = ArrayList<Long>()
    }

    private var inbox = Channel<Msg>(Channel.UNLIMITED)
    private var job: Job? = null
    private var subsHandle: AutoCloseable? = null
    private val sims = LinkedHashMap<Int, Sim>()
    private var previousStates: Map<Int, SimState> = emptyMap()
    private var ambiguityLogged = false
    private var summaryStartNs = 0L
    private var lastSimListLog: String? = null

    override fun onStarted() {
        inbox = Channel(Channel.UNLIMITED)
        val box = inbox
        job = scope.launch {
            // Before the ticker starts: a first tick without the SIM list would report NO_SIM.
            box.trySend(Msg.SubscriptionsChanged)
            val ticker = launch {
                while (isActive) {
                    box.trySend(Msg.Tick)
                    delay(refreshIntervalMs())
                }
            }
            try {
                for (msg in box) handle(msg)
            } finally {
                ticker.cancel()
            }
        }
    }

    override fun onStopped() {
        job?.cancel()
        job = null
        inbox.close()
        subsHandle?.runCatching { close() }
        subsHandle = null
        sims.values.forEach { it.handle?.runCatching { close() } }
        sims.clear()
        previousStates = emptyMap()
        ambiguityLogged = false
        summaryStartNs = 0L
        lastSimListLog = null
    }

    private fun handle(msg: Msg) {
        when (msg) {
            Msg.SubscriptionsChanged -> syncSubscriptions()
            Msg.Tick -> tick()
            is Msg.CellInfo -> sims[msg.subId]?.let { sim ->
                if (msg.fromRequest) sim.requestedAtNs = null
                msg.cells?.let { cells ->
                    noteStaleness(sim, cells)
                    sim.cells = cells
                    publish()
                }
            }
            is Msg.Signal -> sims[msg.subId]?.let {
                it.legs = msg.legs; it.signalTimestampMillis = msg.timestampMillis; it.rawSignal = msg.raw; publish()
            }
            is Msg.Display -> sims[msg.subId]?.let { it.override = msg.override; it.displayNetworkType = msg.networkType; publish() }
            is Msg.Service -> sims[msg.subId]?.let { it.service = msg.service; publish() }
            is Msg.Data -> sims[msg.subId]?.let { sim ->
                val next = (sim.data ?: DataInfo()).withEvent(msg.event)
                for (line in DataStateEvents.diff(msg.subId, sim.data, next)) log("Event: $line")
                if (next != sim.data) { sim.data = next; publish() }
            }
        }
    }

    private fun syncSubscriptions() {
        if (gateway.missingPermissions().isNotEmpty()) {
            updateStatus()
            return
        }
        if (subsHandle == null) {
            subsHandle = runCatching { gateway.observeSubscriptions { inbox.trySend(Msg.SubscriptionsChanged) } }
                .onFailure { log("observeSubscriptions failed: $it") }.getOrNull()
        }
        val all = runCatching { gateway.activeSims() }.getOrElse {
            setStatus(SourceStatus.Error("Reading SIM list failed: ${it.message}"))
            return
        }
        val listText = "Active subscriptions: " + all.joinToString("; ") {
            "subId=${it.subscriptionId} slot=${it.slotIndex} embedded=${it.isEmbedded} carrier=${it.carrier} plmn=${it.plmn}"
        }.ifEmpty { "none" }
        if (listText != lastSimListLog) { // the platform fires the listener once on registration; log only changes
            lastSimListLog = listText
            log(listText)
        }
        val wanted = all.filter { !it.isEmbedded }.associateBy { it.subscriptionId }

        for (id in sims.keys.toList()) {
            if (id !in wanted) {
                sims.remove(id)?.handle?.runCatching { close() }
            }
        }
        for ((id, info) in wanted) {
            val existing = sims[id]
            if (existing != null) {
                sims[id] = Sim(info, existing.handle).also { copyState(existing, it) }
                continue
            }
            val handle = try {
                gateway.listen(id, listenerFor(id))
            } catch (e: SecurityException) {
                setStatus(SourceStatus.MissingPermission(gateway.missingPermissions()))
                log("listen($id) refused: $e")
                continue
            } catch (e: Exception) {
                setStatus(SourceStatus.Error("Listening to SIM $id failed: ${e.message}"))
                log("listen($id) failed: $e")
                continue
            }
            sims[id] = Sim(info, handle)
        }
        updateStatus()
        publish()
        tick()
    }

    private fun copyState(from: Sim, to: Sim) {
        to.cells = from.cells; to.legs = from.legs; to.signalTimestampMillis = from.signalTimestampMillis; to.rawSignal = from.rawSignal; to.override = from.override
        to.displayNetworkType = from.displayNetworkType
        to.service = from.service; to.data = from.data; to.requestedAtNs = from.requestedAtNs; to.lastMeasuredNs = from.lastMeasuredNs
        to.gotCellInfo = from.gotCellInfo; to.freshCount = from.freshCount; to.requestCount = from.requestCount
        to.freshAtNs.addAll(from.freshAtNs)
    }

    private fun listenerFor(subId: Int) = object : SimListener {
        override fun onCellInfo(cells: List<CellObservation>) { inbox.trySend(Msg.CellInfo(subId, cells, false)) }
        override fun onSignalStrength(legs: List<CellSignalLeg>, timestampMillis: Long?, raw: String?) {
            inbox.trySend(Msg.Signal(subId, legs, timestampMillis, raw))
        }
        override fun onDisplayOverride(override: DisplayOverride, networkType: Int?) {
            inbox.trySend(Msg.Display(subId, override, networkType))
        }
        override fun onService(service: ServiceInfo) { inbox.trySend(Msg.Service(subId, service)) }
        override fun onData(event: DataEvent) { inbox.trySend(Msg.Data(subId, event)) }
    }

    private fun tick() {
        updateStatus()
        if (gateway.missingPermissions().isNotEmpty()) return
        val now = time.elapsedNs()
        logRateSummary(now)
        val timeoutNs = maxOf(refreshIntervalMs() * 5, 10_000L) * 1_000_000L
        for ((id, sim) in sims) {
            val pending = sim.requestedAtNs
            if (pending != null && now - pending < timeoutNs) continue // one request at a time
            sim.requestedAtNs = now
            sim.requestCount++
            val box = inbox
            try {
                gateway.requestCellInfoUpdate(id) { cells -> box.trySend(Msg.CellInfo(id, cells, true)) }
            } catch (e: Exception) {
                sim.requestedAtNs = null
                log("requestCellInfoUpdate($id) failed: $e")
            }
        }
    }

    private fun updateStatus() {
        val missing = gateway.missingPermissions()
        val status = when {
            missing.isNotEmpty() -> SourceStatus.MissingPermission(missing)
            gateway.isAirplaneMode() -> SourceStatus.Disabled(DisabledReason.AIRPLANE_MODE)
            sims.isEmpty() -> SourceStatus.Disabled(DisabledReason.NO_SIM)
            !gateway.isLocationEnabled() -> SourceStatus.Disabled(DisabledReason.LOCATION_OFF)
            else -> SourceStatus.Running
        }
        if (status != this.status.value) setStatus(status)
    }

    /**
     * Counts platform measurements that are newer than the last one (a request can be answered with cached cells).
     * [logRateSummary] reports the rate, which answers how often this phone really refreshes cell info.
     */
    private fun noteStaleness(sim: Sim, cells: List<CellObservation>) {
        sim.gotCellInfo = true
        val newest = cells.mapNotNull { it.measuredElapsedNs }.maxOrNull() ?: return
        val last = sim.lastMeasuredNs
        if (last == null || newest > last) {
            sim.lastMeasuredNs = newest
            sim.freshCount++
            sim.freshAtNs.add(newest)
        }
    }

    private fun logRateSummary(now: Long) {
        if (summaryStartNs == 0L) summaryStartNs = now
        if (now - summaryStartNs < SUMMARY_EVERY_NS) return
        val seconds = (now - summaryStartNs) / 1_000_000_000L
        for (sim in sims.values) {
            val gaps = sim.freshAtNs.zipWithNext { a, b -> (b - a) / 1_000_000L }.sorted()
            val median = if (gaps.isEmpty()) "n/a" else "${gaps[gaps.size / 2]} ms"
            log(
                "SIM ${sim.info.subscriptionId}: ${sim.freshCount} new cell-info measurements in ${seconds}s " +
                    "(${sim.requestCount} requests), median gap between measurements $median",
            )
            sim.freshCount = 0; sim.requestCount = 0; sim.freshAtNs.clear()
        }
        summaryStartNs = now
    }

    private fun publish() {
        val inputs = sims.values.map { SimInput(it.info.subscriptionId, it.info.plmn, it.cells) }
        val assigned = SimAssignment.assign(inputs)
        if (assigned.samePlmnAmbiguity && !ambiguityLogged) {
            ambiguityLogged = true
            log("Both SIMs share a PLMN: cells assigned by which SIM's callback delivered them")
        }
        val dataSub = runCatching { gateway.defaultDataSubscriptionId() }.getOrDefault(-1)
        val readings = sims.values.map { sim ->
            SimCellReading(
                subscriptionId = sim.info.subscriptionId,
                slotIndex = sim.info.slotIndex,
                carrier = sim.info.carrier,
                simPlmn = sim.info.plmn,
                isDataSim = sim.info.subscriptionId == dataSub,
                service = sim.service,
                displayOverride = sim.override,
                cells = assigned.bySubscription[sim.info.subscriptionId].orEmpty(),
                signalLegs = sim.legs,
                rawSignalStrength = sim.rawSignal,
                deliveredCells = sim.cells,
                signalTimestampMillis = sim.signalTimestampMillis,
                displayNetworkType = sim.displayNetworkType,
                data = sim.data,
            )
        }.sortedBy { it.slotIndex }
        logEvents(readings)
        val newest = readings.flatMap { r -> r.cells.mapNotNull { it.measuredElapsedNs } }.maxOrNull()
        emit(ReadingBatch(time.elapsedNs(), time.wallMs(), readings, measuredElapsedNs = newest))
    }

    private fun logEvents(readings: List<SimCellReading>) {
        // A SIM joins the event stream once its service state is known, so start-up does not look like service changes.
        val ready = sims.values.filter { it.gotCellInfo }.map { it.info.subscriptionId }.toSet()
        val states = simStatesOf(readings, ready)
        for (e in CellEvents.diff(previousStates, states)) log("Event: " + describe(e))
        previousStates = states
    }

    private fun describe(e: CellEvent): String = when (e) {
        is CellEvent.SimAdded -> "SIM ${e.subscriptionId} added"
        is CellEvent.SimRemoved -> "SIM ${e.subscriptionId} removed"
        is CellEvent.ServiceLost -> "SIM ${e.subscriptionId} service lost"
        is CellEvent.ServiceRegained -> "SIM ${e.subscriptionId} service regained"
        is CellEvent.ModeChange -> "SIM ${e.subscriptionId} mode ${e.from?.text} -> ${e.to?.text}"
        is CellEvent.Handover ->
            "SIM ${e.subscriptionId} ${e.rat} handover pci ${e.from.pci}/ch ${e.from.channel}/cell ${e.from.cellId} -> " +
                "pci ${e.to.pci}/ch ${e.to.channel}/cell ${e.to.cellId}"
    }
}
