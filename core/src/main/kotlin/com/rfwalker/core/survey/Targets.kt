package com.rfwalker.core.survey

import com.rfwalker.core.model.Rat

/**
 * What a session measures. The [text] form is what the database stores in `targetKey`; [parse] reverses it exactly
 * (an SSID may contain colons, spaces or any Unicode).
 */
sealed interface TargetKey {
    val text: String

    /** A SIM by physical slot: [simNumber] 1 or 2 = slot index + 1. */
    data class CellSim(val simNumber: Int) : TargetKey {
        init { require(simNumber == 1 || simNumber == 2) { "simNumber must be 1 or 2, was $simNumber" } }
        override val text: String get() = "$CELL_PREFIX$simNumber"
    }

    data object WifiConnected : TargetKey {
        override val text: String get() = WIFI_CONNECTED
    }

    /** A watched SSID. A hidden (blank) SSID can never be a target. */
    data class WifiSsid(val ssid: String) : TargetKey {
        init { require(ssid.isNotBlank()) { "ssid must not be blank" } }
        override val text: String get() = "$SSID_PREFIX$ssid"
    }

    /** A starred Bluetooth device; the address is kept upper-case so keys compare case-insensitively. */
    class Ble(address: String) : TargetKey {
        val address: String = address.uppercase()
        init { require(this.address.isNotBlank()) { "address must not be blank" } }
        override val text: String get() = "$BLE_PREFIX$address"
        override fun equals(other: Any?): Boolean = other is Ble && other.address == address
        override fun hashCode(): Int = address.hashCode()
        override fun toString(): String = "Ble(address=$address)"
    }

    data object Gnss : TargetKey {
        override val text: String get() = GNSS
    }

    companion object {
        private const val CELL_PREFIX = "CELL:SIM"
        private const val WIFI_CONNECTED = "WIFI:CONNECTED"
        private const val SSID_PREFIX = "WIFI:SSID:"
        private const val BLE_PREFIX = "BLE:"
        private const val GNSS = "GNSS"

        /** The key for [text], or null for anything unknown or invalid. */
        fun parse(text: String): TargetKey? = when {
            text == WIFI_CONNECTED -> WifiConnected
            text == GNSS -> Gnss
            text.startsWith(SSID_PREFIX) -> text.removePrefix(SSID_PREFIX).takeIf { it.isNotBlank() }?.let(::WifiSsid)
            text.startsWith(CELL_PREFIX) -> text.removePrefix(CELL_PREFIX).toIntOrNull()
                ?.takeIf { it == 1 || it == 2 }?.let(::CellSim)
            text.startsWith(BLE_PREFIX) -> text.removePrefix(BLE_PREFIX).takeIf { it.isNotBlank() }?.let(::Ble)
            else -> null
        }
    }
}

enum class SessionKind { TIMED, LOG }

const val TIMED_LENGTH_DEFAULT_S = 30
const val TIMED_LENGTH_MIN_S = 10
const val TIMED_LENGTH_MAX_S = 120

/** A TIMED session lasts 10..120 s (design); a stored value outside that is clamped. */
fun coerceTimedLengthS(s: Int): Int = s.coerceIn(TIMED_LENGTH_MIN_S, TIMED_LENGTH_MAX_S)

/** Metric names stored in `reading.metric` and `metric_stat.metric`; cellular names carry the RAT. */
enum class SurveyMetric(val code: String, val unit: String, val rat: Rat?) {
    NR_SS_RSRP("NR.SS_RSRP", "dBm", Rat.NR),
    NR_SS_RSRQ("NR.SS_RSRQ", "dB", Rat.NR),
    NR_SS_SINR("NR.SS_SINR", "dB", Rat.NR),
    LTE_RSRP("LTE.RSRP", "dBm", Rat.LTE),
    LTE_RSRQ("LTE.RSRQ", "dB", Rat.LTE),
    LTE_SINR("LTE.SINR", "dB", Rat.LTE),
    UMTS_RSCP("UMTS.RSCP", "dBm", Rat.UMTS),
    UMTS_ECNO("UMTS.ECNO", "dB", Rat.UMTS),
    GSM_RSSI("GSM.RSSI", "dBm", Rat.GSM),
    WIFI_RSSI("WIFI.RSSI", "dBm", null),
    BLE_RSSI("BLE.RSSI", "dBm", null),
    GNSS_TOP4_CN0("GNSS.TOP4_CN0", "dB-Hz", null),
    GNSS_USED("GNSS.USED", "count", null),
    ;

    companion object {
        private val byCode = entries.associateBy { it.code }

        fun fromCode(code: String): SurveyMetric? = byCode[code]

        /** Same order as `Metrics.primary` in cellular/Quality.kt. */
        fun primaryFor(rat: Rat): SurveyMetric = when (rat) {
            Rat.NR -> NR_SS_RSRP
            Rat.LTE -> LTE_RSRP
            Rat.UMTS -> UMTS_RSCP
            Rat.GSM -> GSM_RSSI
        }

        /** Same order as `Metrics.secondary` in cellular/Quality.kt. */
        fun secondaryFor(rat: Rat): List<SurveyMetric> = when (rat) {
            Rat.NR -> listOf(NR_SS_SINR)
            Rat.LTE -> listOf(LTE_RSRQ, LTE_SINR)
            Rat.UMTS -> listOf(UMTS_ECNO)
            Rat.GSM -> emptyList()
        }
    }
}
