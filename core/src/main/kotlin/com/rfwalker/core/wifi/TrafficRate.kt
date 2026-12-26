package com.rfwalker.core.wifi

import com.rfwalker.core.model.IfaceCounters
import java.util.Locale

/** Bytes per second over one interval; a null direction means its counter was unsupported or went backwards. */
data class TrafficRate(val rxBytesPerSec: Double?, val txBytesPerSec: Double?) {
    companion object {
        /**
         * Rate between two counter samples taken at [prevNs] and [nowNs] (elapsed realtime). Null when there is no
         * previous sample, the interface changed, or no time passed: nothing is guessed across those gaps.
         */
        fun between(prev: IfaceCounters?, prevNs: Long, now: IfaceCounters, nowNs: Long): TrafficRate? {
            if (prev == null || prev.interfaceName != now.interfaceName || nowNs <= prevNs) return null
            val secs = (nowNs - prevNs) / 1e9
            fun rate(a: Long?, b: Long?): Double? = if (a == null || b == null || b < a) null else (b - a) / secs
            return TrafficRate(rate(prev.rxBytes, now.rxBytes), rate(prev.txBytes, now.txBytes))
        }

        fun format(bytesPerSec: Double?): String = when {
            bytesPerSec == null -> "—"
            bytesPerSec < 1_000 -> "${bytesPerSec.toLong()} B/s"
            bytesPerSec < 1_000_000 -> String.format(Locale.ROOT, "%.1f kB/s", bytesPerSec / 1_000)
            else -> String.format(Locale.ROOT, "%.1f MB/s", bytesPerSec / 1_000_000)
        }
    }
}
