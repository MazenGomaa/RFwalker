package com.rfwalker.core.quality

import com.rfwalker.core.cellular.MetricKind
import com.rfwalker.core.cellular.Plausibility
import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.cellular.QualityTable
import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.format.JsonText

enum class ThresholdGroup { CELLULAR, CELLULAR_5G, WIFI, BLUETOOTH, GNSS }

/** Every editable threshold card, in display order (build 23a, Settings > Quality thresholds). */
enum class ThresholdKey(
    val title: String,
    val unit: String,
    val editRange: ClosedFloatingPointRange<Double>,
    val group: ThresholdGroup,
) {
    LTE_RSRP("LTE RSRP", "dBm", Plausibility.range(MetricKind.RSRP), ThresholdGroup.CELLULAR),
    LTE_RSRQ("LTE RSRQ", "dB", Plausibility.range(MetricKind.RSRQ), ThresholdGroup.CELLULAR),
    LTE_SINR("LTE SINR", "dB", Plausibility.range(MetricKind.SINR), ThresholdGroup.CELLULAR),
    UMTS_RSCP("3G RSCP", "dBm", Plausibility.range(MetricKind.RSCP), ThresholdGroup.CELLULAR),
    UMTS_ECNO("3G Ec/No", "dB", Plausibility.range(MetricKind.ECNO), ThresholdGroup.CELLULAR),
    GSM_RSSI("2G RSSI", "dBm", Plausibility.range(MetricKind.GSM_RSSI), ThresholdGroup.CELLULAR),
    NR_RSRP("5G SS-RSRP", "dBm", Plausibility.range(MetricKind.NR_RSRP), ThresholdGroup.CELLULAR_5G),
    NR_RSRQ("5G SS-RSRQ", "dB", Plausibility.range(MetricKind.NR_RSRQ), ThresholdGroup.CELLULAR_5G),
    NR_SINR("5G SS-SINR", "dB", Plausibility.range(MetricKind.NR_SINR), ThresholdGroup.CELLULAR_5G),
    WIFI_RSSI("Wi-Fi RSSI", "dBm", -100.0..-30.0, ThresholdGroup.WIFI),
    BLE_RSSI("Bluetooth RSSI", "dBm", -100.0..-30.0, ThresholdGroup.BLUETOOTH),
    GNSS_CN0("GNSS C/N0", "dB-Hz", 10.0..50.0, ThresholdGroup.GNSS),
    ;

    companion object {
        fun of(kind: MetricKind): ThresholdKey = when (kind) {
            MetricKind.RSRP -> LTE_RSRP
            MetricKind.RSRQ -> LTE_RSRQ
            MetricKind.SINR -> LTE_SINR
            MetricKind.RSCP -> UMTS_RSCP
            MetricKind.ECNO -> UMTS_ECNO
            MetricKind.GSM_RSSI -> GSM_RSSI
            MetricKind.NR_RSRP -> NR_RSRP
            MetricKind.NR_RSRQ -> NR_RSRQ
            MetricKind.NR_SINR -> NR_SINR
        }
    }
}

enum class Cut { EXCELLENT, GOOD, FAIR }

/**
 * The user's quality thresholds. Only derived colours, quality words, flags and ranking follow them; stored readings
 * never change. A key not in [values] has its default. Every stored entry is strictly decreasing and inside its
 * key's [ThresholdKey.editRange]; [parse] drops any entry that is not.
 */
data class ThresholdSet(val values: Map<ThresholdKey, Thresholds>) {
    operator fun get(k: ThresholdKey): Thresholds = values[k] ?: DEFAULT_VALUES.getValue(k)

    fun with(k: ThresholdKey, t: Thresholds): ThresholdSet =
        if (t == DEFAULT_VALUES[k]) reset(k) else ThresholdSet(values + (k to t))

    fun reset(k: ThresholdKey): ThresholdSet = ThresholdSet(values - k)

    fun edited(): Set<ThresholdKey> = values.keys.filterTo(LinkedHashSet()) { values[it] != DEFAULT_VALUES[it] }

    fun quality(): QualityTable =
        QualityTable(MetricKind.entries.associateWith { get(ThresholdKey.of(it)) })

    /** Moves one cut by [deltaDb]. Null (refused) when the result breaks the order or leaves the edit range. */
    fun step(k: ThresholdKey, cut: Cut, deltaDb: Int): ThresholdSet? {
        val t = get(k)
        val moved = when (cut) {
            Cut.EXCELLENT -> listOf(t.excellent + deltaDb, t.good, t.fair)
            Cut.GOOD -> listOf(t.excellent, t.good + deltaDb, t.fair)
            Cut.FAIR -> listOf(t.excellent, t.good, t.fair + deltaDb)
        }
        return valid(k, moved)?.let { with(k, it) }
    }

    /** All 12 keys, name → [excellent, good, fair]: the `"thresholds"` object of a session's settings snapshot. */
    fun snapshotMap(): Map<String, List<Double>> =
        ThresholdKey.entries.associate { it.name to listOf(get(it).excellent, get(it).good, get(it).fair) }

    /** Edited keys only: `{"WIFI_RSSI":[-55.0,-67.0,-80.0]}`. */
    fun toJson(): String = JsonText.value(
        edited().associate { it.name to listOf(get(it).excellent, get(it).good, get(it).fair) },
    )

    companion object {
        private val DEFAULT_VALUES: Map<ThresholdKey, Thresholds> = mapOf(
            ThresholdKey.LTE_RSRP to Thresholds(-80.0, -90.0, -100.0),
            ThresholdKey.LTE_RSRQ to Thresholds(-10.0, -15.0, -20.0),
            ThresholdKey.LTE_SINR to Thresholds(20.0, 13.0, 0.0),
            ThresholdKey.UMTS_RSCP to Thresholds(-75.0, -85.0, -100.0),
            ThresholdKey.UMTS_ECNO to Thresholds(-6.0, -10.0, -14.0),
            ThresholdKey.GSM_RSSI to Thresholds(-70.0, -85.0, -100.0),
            ThresholdKey.NR_RSRP to Thresholds(-80.0, -90.0, -100.0),
            ThresholdKey.NR_RSRQ to Thresholds(-10.0, -15.0, -20.0),
            ThresholdKey.NR_SINR to Thresholds(20.0, 13.0, 0.0),
            ThresholdKey.WIFI_RSSI to Thresholds(-50.0, -67.0, -80.0),
            ThresholdKey.BLE_RSSI to Thresholds(-60.0, -75.0, -90.0),
            ThresholdKey.GNSS_CN0 to Thresholds(38.0, 30.0, 22.0),
        )

        val DEFAULTS: ThresholdSet = ThresholdSet(emptyMap())

        /** Never throws: null, garbage or a bad entry gives that key's default; unknown keys are ignored. */
        fun parse(json: String?): ThresholdSet {
            val obj = json?.let { JsonText.parseObject(it) } ?: return DEFAULTS
            var s = DEFAULTS
            for ((name, v) in obj) {
                val k = ThresholdKey.entries.firstOrNull { it.name == name } ?: continue
                val nums = (v as? List<*>)?.map { it as? Double ?: return@map null } ?: continue
                if (nums.any { it == null }) continue
                valid(k, nums.filterNotNull())?.let { s = s.with(k, it) }
            }
            return s
        }

        private fun valid(k: ThresholdKey, v: List<Double>): Thresholds? {
            if (v.size != 3 || v.any { it !in k.editRange }) return null
            if (!(v[0] > v[1] && v[1] > v[2])) return null
            return Thresholds(v[0], v[1], v[2])
        }
    }
}

/** Range text per quality word: "≥ −50", "−50…−67", "−67…−80", "< −80" (U+2212 minus, no unit). */
object RangeLabels {
    @Suppress("UNUSED_PARAMETER")
    fun of(t: Thresholds, unit: String): Map<Quality, String> = mapOf(
        Quality.EXCELLENT to "≥ ${num(t.excellent)}",
        Quality.GOOD to "${num(t.excellent)}…${num(t.good)}",
        Quality.FAIR to "${num(t.good)}…${num(t.fair)}",
        Quality.POOR to "< ${num(t.fair)}",
    )
}

/** Session details line(s): how the thresholds at the session's start differ from now (build 23a). */
object ThresholdsAtStart {
    /** Empty for sessions recorded before 23a ([start] null). */
    fun lines(start: ThresholdSet?, now: ThresholdSet): List<String> {
        start ?: return emptyList()
        val differ = ThresholdKey.entries.filter { start[it] != now[it] }
        if (differ.isEmpty()) return listOf("Thresholds at start: same as now")
        return listOf("Thresholds at start:") + differ.map { k ->
            val t = start[k]
            "${k.title} ${listOf(t.excellent, t.good, t.fair).joinToString(" / ") { num(it) }} ${k.unit}"
        }
    }
}

/** A threshold as text: whole numbers without ".0", U+2212 minus ("−80", "38"). */
fun thresholdText(v: Double): String = num(v)

private fun num(v: Double): String {
    val text = if (v == Math.floor(v)) v.toLong().toString() else v.toString()
    return text.replace('-', '−')
}
