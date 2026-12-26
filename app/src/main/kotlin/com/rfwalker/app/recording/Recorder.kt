package com.rfwalker.app.recording

import com.rfwalker.app.data.EventEntity
import com.rfwalker.app.data.ReadingEntity
import com.rfwalker.app.data.SecondRows
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.format.JsonText
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceOwner
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.survey.CellularEventTracker
import com.rfwalker.core.survey.EventType
import com.rfwalker.core.survey.TargetKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/** Where the recorder's rows go; the app binds it to `RecorderDao.writeSecond` (one transaction per call). */
fun interface RecorderSink {
    suspend fun write(rows: SecondRows)
}

data class RecorderConfig(
    val sessionId: Long,
    val sources: Set<SourceId>,
    val watchedSsids: Set<String>,
    val bleTargets: Set<String>,
    val storeGnssPosition: Boolean,
)

/** One live line: [valueText] is the target's current headline value, [rowsStored] its `reading` rows so far. */
data class TargetLive(val targetKey: String, val label: String, val valueText: String, val rowsStored: Int)

data class RecorderLive(
    val activeNs: Long = 0,
    val paused: Boolean = false,
    val targets: List<TargetLive> = emptyList(),
    val bleDevices: Int = 0,
    val totalRows: Int = 0,
)

const val RECORDER_OWNER = "service.recorder"

/**
 * Holds the enabled sources as owner [RECORDER_OWNER], maps every batch to rows ([RowMapping]), buffers them and
 * writes one sink call per second. Paused time stores nothing: the sources are released (so the radios really stop)
 * and a batch received before the latest start/resume is dropped (a source shared with a screen replays its last
 * batch). A failed write keeps its rows for the next second; at most [MAX_BUFFER_NS] of rows are kept. Classic
 * Bluetooth discovery is never started here.
 */
class Recorder(
    private val sources: Map<SourceId, RadioSource<*>>,
    private val sink: RecorderSink,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
) {
    companion object {
        const val FLUSH_MS = 1_000L
        const val MAX_BUFFER_NS = 60_000_000_000L
    }

    private val owner = SourceOwner(RECORDER_OWNER)
    private val lock = Any()
    private val writeMutex = Mutex()

    private var config: RecorderConfig? = null
    private var held: List<RadioSource<*>> = emptyList()
    private var collectors: List<Job> = emptyList()
    private var ticker: Job? = null
    private val pending = ArrayDeque<Pair<Long, SecondRows>>()
    private var acceptFromNs = Long.MAX_VALUE
    private var paused = false
    private var activeBeforeNs = 0L
    private var runningSinceNs: Long? = null
    private var tracker = CellularEventTracker()
    /** Newest physical-slot SIM readings (cellular rows are written from these once a second). */
    private var latestSims: List<SimCellReading> = emptyList()
    /** Per slot index, the cells last written as snapshots. */
    private val snapshotCells = HashMap<Int, List<CellObservation>>()

    private val targets = LinkedHashMap<String, TargetLive>()
    private var bleDevices = 0
    private var totalRows = 0
    private val _live = MutableStateFlow(RecorderLive())
    val live: StateFlow<RecorderLive> = _live.asStateFlow()

    /** Recording time so far, without paused time. */
    fun activeNs(): Long = synchronized(lock) {
        activeBeforeNs + (runningSinceNs?.let { time.elapsedNs() - it } ?: 0L)
    }

    fun start(config: RecorderConfig) {
        synchronized(lock) {
            check(this.config == null) { "recorder already started" }
            this.config = config
            tracker = CellularEventTracker()
        }
        hold()
        ticker = scope.launch {
            while (isActive) {
                delay(FLUSH_MS)
                cellularTick()
                flush()
                publishLive()
            }
        }
    }

    fun pause() {
        synchronized(lock) {
            if (config == null || paused) return
            paused = true
            val now = time.elapsedNs()
            runningSinceNs?.let { activeBeforeNs += now - it }
            runningSinceNs = null
        }
        event(EventType.PAUSE, "{}")
        release()
        publishLive()
        scope.launch { flush() }
    }

    fun resume() {
        synchronized(lock) {
            if (config == null || !paused) return
            paused = false
        }
        event(EventType.RESUME, "{}")
        hold()
        publishLive()
    }

    /** A recorder event (rate_change, …), buffered like rows; written even while paused. */
    fun event(type: String, detailJson: String) {
        val sid = synchronized(lock) { config?.sessionId } ?: return
        add(time.elapsedNs(), SecondRows(events = listOf(EventEntity(sessionId = sid, elapsedNs = time.elapsedNs(), wallMs = time.wallMs(), type = type, detailJson = detailJson))))
    }

    /** Final flush and release of every source. Safe to call twice. */
    suspend fun stop() {
        val wasRunning = synchronized(lock) {
            if (config == null) return
            runningSinceNs?.let { activeBeforeNs += time.elapsedNs() - it }
            runningSinceNs = null
            paused = true
            true
        }
        ticker?.cancel()
        ticker = null
        if (wasRunning) release()
        flush()
        synchronized(lock) {
            if (pending.isNotEmpty()) log("Recorder: ${pending.sumOf { it.second.size }} rows not written at stop")
            pending.clear()
            config = null
        }
    }

    private fun hold() {
        val cfg = synchronized(lock) { config } ?: return
        val now = time.elapsedNs()
        synchronized(lock) {
            acceptFromNs = now
            runningSinceNs = now
        }
        // Holding the sources again restarts them (SIMs reappear one by one): a new baseline, not SIM events. No reading
        // from before is repeated, and the first cells after a resume are stored as snapshots again.
        synchronized(lock) {
            tracker = CellularEventTracker()
            latestSims = emptyList()
            snapshotCells.clear()
        }
        val list = cfg.sources.mapNotNull { sources[it] }
        val jobs = ArrayList<Job>()
        for (s in list) {
            jobs += scope.launch { s.status.collect { st -> statusEvent(s.id, st) } }
            jobs += scope.launch { s.readings.collect { b -> onBatch(s.id, b) } }
            s.start(owner)
        }
        synchronized(lock) {
            held = list
            collectors = jobs
        }
    }

    private fun release() {
        val (list, jobs) = synchronized(lock) {
            val r = held to collectors
            held = emptyList(); collectors = emptyList()
            acceptFromNs = Long.MAX_VALUE
            r
        }
        jobs.forEach { it.cancel() }
        list.forEach { it.stop(owner) }
    }

    private fun statusEvent(id: SourceId, s: SourceStatus) {
        val (name, detail) = when (s) {
            SourceStatus.Idle -> "Idle" to null
            SourceStatus.Running -> "Running" to null
            is SourceStatus.Throttled -> "Throttled" to null
            is SourceStatus.MissingPermission -> "MissingPermission" to s.permissions.joinToString(",")
            is SourceStatus.Disabled -> "Disabled" to s.reason.name
            is SourceStatus.Error -> "Error" to s.message
        }
        event(EventType.SOURCE_STATUS, JsonText.obj("source" to id.name, "status" to name, "detail" to detail))
    }

    @Suppress("UNCHECKED_CAST")
    private fun onBatch(id: SourceId, b: ReadingBatch<*>) {
        val cfg = synchronized(lock) {
            if (paused || b.elapsedNs < acceptFromNs) return
            config
        } ?: return
        val sid = cfg.sessionId
        val rows = when (id) {
            SourceId.CELLULAR -> {
                // Every callback re-emits both SIMs, so a batch is not a new measurement (build 18b): keep the newest
                // reading per SIM for the 1 s tick, and store snapshots only for a SIM whose cells changed.
                val cb = b as ReadingBatch<SimCellReading>
                val sims = RowMapping.physicalSims(cb.items)
                val (events, newCells) = synchronized(lock) {
                    latestSims = sims
                    val changed = sims.filter { it.cells.isNotEmpty() && snapshotCells[it.slotIndex] != it.cells }
                    changed.forEach { snapshotCells[it.slotIndex] = it.cells }
                    tracker.next(cb.items) to changed
                }
                SecondRows(
                    cellSnapshots = RowMapping.cellSnapshots(sid, b, newCells),
                    events = events.map {
                        EventEntity(sessionId = sid, elapsedNs = b.elapsedNs, wallMs = b.wallMs, type = it.type, detailJson = it.detailJson)
                    },
                )
            }
            SourceId.WIFI -> RowMapping.wifi(sid, b as ReadingBatch<WifiReading>, cfg.watchedSsids)
            SourceId.BLE -> RowMapping.ble(sid, b as ReadingBatch<BtReading>, cfg.bleTargets)
            SourceId.GNSS -> RowMapping.gnss(sid, b as ReadingBatch<GnssReading>, cfg.storeGnssPosition)
            else -> return
        }
        noteLive(rows)
        synchronized(lock) { if (id == SourceId.BLE) bleDevices = rows.bleSeen.size }
        add(b.elapsedNs, rows)
    }

    /** The 1 s cellular rows: one per SIM from the newest reading kept by [onBatch] ([RowMapping.cellularSecond]). */
    private fun cellularTick() {
        val (cfg, sims) = synchronized(lock) {
            val c = config ?: return
            if (paused || SourceId.CELLULAR !in c.sources) return
            c to latestSims
        }
        val now = time.elapsedNs()
        val rows = RowMapping.cellularSecond(cfg.sessionId, now, time.wallMs(), sims)
        noteLive(rows)
        add(now, rows)
    }

    private fun noteLive(rows: SecondRows) = synchronized(lock) {
        rows.readings.groupBy { it.targetKey }.forEach { (key, list) ->
            val old = targets[key]
            targets[key] = TargetLive(key, labelOf(key), valueText(list.first()), (old?.rowsStored ?: 0) + list.size)
        }
        rows.cellSamples.filter { it.rat == null }.forEach { s ->
            val key = TargetKey.CellSim(s.simSlot + 1).text
            targets[key] = TargetLive(key, labelOf(key), "No service", targets[key]?.rowsStored ?: 0)
        }
    }

    private fun add(atNs: Long, rows: SecondRows) {
        if (rows.isEmpty()) return
        synchronized(lock) {
            pending.addLast(atNs to rows)
            totalRows += rows.size
        }
    }

    private suspend fun flush() = writeMutex.withLock {
        val batch = synchronized(lock) {
            if (pending.isEmpty()) return@withLock
            val taken = pending.toList()
            pending.clear()
            taken
        }
        val rows = batch.fold(SecondRows()) { acc, p -> acc + p.second }
        try {
            sink.write(rows)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Recorder: write failed, retrying next second: $e")
            synchronized(lock) {
                batch.asReversed().forEach { pending.addFirst(it) }
                val cutoff = time.elapsedNs() - MAX_BUFFER_NS
                var dropped = 0
                while (pending.isNotEmpty() && pending.first().first < cutoff) dropped += pending.removeFirst().second.size
                if (dropped > 0) log("Recorder: dropped $dropped rows older than 60 s (writes keep failing)")
            }
        }
    }

    private fun publishLive() {
        _live.value = synchronized(lock) {
            RecorderLive(
                activeNs = activeBeforeNs + (runningSinceNs?.let { time.elapsedNs() - it } ?: 0L),
                paused = paused,
                targets = targets.values.sortedBy { it.targetKey },
                bleDevices = bleDevices,
                totalRows = totalRows,
            )
        }
    }

    private fun labelOf(key: String): String = when (val t = TargetKey.parse(key)) {
        is TargetKey.CellSim -> "SIM${t.simNumber}"
        TargetKey.WifiConnected -> "Wi-Fi"
        is TargetKey.WifiSsid -> "Wi-Fi ${t.ssid}"
        is TargetKey.Ble -> "BLE ${t.address}"
        TargetKey.Gnss -> "GNSS"
        null -> key
    }

    private fun valueText(r: ReadingEntity): String {
        val v = String.format(Locale.ROOT, "%.0f", r.value)
        return when (r.unit) {
            "count" -> "$v used"
            else -> listOfNotNull("$v ${r.unit}", r.rat).joinToString(" ")
        }
    }
}
