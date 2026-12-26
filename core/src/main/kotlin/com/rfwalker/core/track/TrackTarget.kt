package com.rfwalker.core.track

import com.rfwalker.core.gnss.GnssBand
import com.rfwalker.core.gnss.GnssBands
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.Rat

/**
 * What the Track screen follows. [text] is the route argument and round-trips through [parse] exactly.
 * Units: dBm for BLE / Wi-Fi / cell (the cell's primary metric), dB-Hz for a GNSS signal.
 */
sealed interface TrackTarget {
    val text: String
    val unit: String

    /** A BLE device by address (upper case). A rotating random address cannot be followed across rotations. */
    data class Ble private constructor(val address: String) : TrackTarget {
        override val text get() = "BLE:$address"
        override val unit get() = "dBm"

        companion object {
            operator fun invoke(address: String) = Ble(address.uppercase())
        }
    }

    /** A Wi-Fi access point by BSSID (lower case). */
    data class WifiAp private constructor(val bssid: String) : TrackTarget {
        override val text get() = "WIFI:AP:$bssid"
        override val unit get() = "dBm"

        companion object {
            operator fun invoke(bssid: String) = WifiAp(bssid.lowercase())
        }
    }

    /**
     * A cell seen by one SIM ([simNumber] = slot index + 1). Matched by RAT + channel + PCI/PSC, or RAT + channel +
     * cell ID when the cell has no PCI (GSM), so the same PCI on another channel is never taken for it.
     */
    data class Cell(val simNumber: Int, val rat: Rat, val pci: Int?, val channel: Int?, val cellId: Long?) : TrackTarget {
        override val text get() = "CELL:$simNumber:${rat.name}:${pci.orBlank()}:${channel.orBlank()}:${cellId.orBlank()}"
        override val unit get() = "dBm"

        companion object {
            /** The cell ID is kept only when there is no PCI/PSC to match by (GSM), so the target stays stable. */
            fun of(simNumber: Int, o: CellObservation) = of(simNumber, o.identity)

            fun of(simNumber: Int, id: CellIdentity) = Cell(simNumber, id.rat, id.pci, id.channel, if (id.pci == null) id.cellId else null)

            /** False for a cell that could not be found again: no PCI/PSC and no cell ID (2G floor reports). */
            fun canTrack(id: CellIdentity) = id.pci != null || id.cellId != null
        }
    }

    /** One GNSS signal: a satellite on one band group (a dual-frequency satellite is two targets). */
    data class GnssSat(val constellationCode: Int, val svid: Int, val band: GnssBand) : TrackTarget {
        override val text get() = "GNSS:$constellationCode:$svid:${band.name}"
        override val unit get() = "dB-Hz"

        companion object {
            fun of(s: GnssSatReading) = GnssSat(s.constellationCode, s.svid, GnssBands.of(s.carrierFreqHz))
        }
    }

    companion object {
        private val MAC = Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}")

        fun parse(text: String): TrackTarget? {
            when {
                text.startsWith("BLE:") -> return text.removePrefix("BLE:").takeIf { MAC.matches(it) }?.let { Ble(it) }
                text.startsWith("WIFI:AP:") -> return text.removePrefix("WIFI:AP:").takeIf { MAC.matches(it) }?.let { WifiAp(it) }
            }
            val p = text.split(':')
            return when (p.firstOrNull()) {
                "CELL" -> {
                    if (p.size != 6) return null
                    val sim = p[1].toIntOrNull() ?: return null
                    val rat = Rat.entries.firstOrNull { it.name == p[2] } ?: return null
                    val pci = p[3].optional { it.toIntOrNull() } ?: return null
                    val channel = p[4].optional { it.toIntOrNull() } ?: return null
                    val cellId = p[5].optional { it.toLongOrNull() } ?: return null
                    Cell(sim, rat, pci.v, channel.v, cellId.v)
                }
                "GNSS" -> {
                    if (p.size != 4) return null
                    val code = p[1].toIntOrNull() ?: return null
                    val svid = p[2].toIntOrNull() ?: return null
                    val band = GnssBand.entries.firstOrNull { it.name == p[3] } ?: return null
                    GnssSat(code, svid, band)
                }
                else -> null
            }
        }

        private fun Any?.orBlank() = this?.toString() ?: "_"

        /** "_" → [Opt] holding null; a number → [Opt] holding it; anything else → null (invalid). */
        private fun <T : Any> String.optional(conv: (String) -> T?): Opt<T>? =
            if (this == "_") Opt(null) else conv(this)?.let { Opt(it) }

        private class Opt<T>(val v: T?)
    }
}
