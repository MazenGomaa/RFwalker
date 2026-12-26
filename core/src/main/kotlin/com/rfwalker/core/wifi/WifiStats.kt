package com.rfwalker.core.wifi

import com.rfwalker.core.cellular.Quality
import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkReading
import kotlin.math.roundToInt

/**
 * One 20 MHz channel. [primaryAps] use it as their primary channel; [overlappingAps] occupy any part of it
 * (a 40/80/160 MHz AP counts on every channel it covers). [interferenceDbm] is [Congestion.score] for the 20 MHz
 * channel, null when nothing overlaps. [meanUtilizationPct] is the mean BSS Load utilisation reported by the
 * [utilizationReporters] APs whose primary channel this is; null when none report it.
 */
data class ChannelLoad(
    val band: WifiBand,
    val channel: Int,
    val primaryAps: Int,
    val overlappingAps: Int,
    val strongestDbm: Int?,
    val interferenceDbm: Double?,
    val meanUtilizationPct: Int?,
    val utilizationReporters: Int,
)

/** "Occupied" = at least one AP this phone can see overlaps the channel. "Free" = none seen. */
data class BandOccupancy(val band: WifiBand, val channels: List<ChannelLoad>) {
    val occupied: Int get() = channels.count { it.overlappingAps > 0 }
    val free: Int get() = channels.size - occupied
}

/** Neighbours of the connected AP: other APs on the same primary channel, and other APs overlapping its span. */
data class LinkNeighbours(
    val band: WifiBand,
    val channel: Int,
    val coChannelAps: Int,
    val overlappingAps: Int,
    val strongestOtherDbm: Int?,
)

data class WifiStatsSummary(
    val apCount: Int,
    val networkCount: Int,
    val hiddenCount: Int,
    val apsPerBand: Map<WifiBand, Int>,
    val multiApSsids: Map<String, Int>,
    /** APs per quality word, classed by the user's Wi-Fi RSSI thresholds. */
    val signal: Map<Quality, Int>,
    val security: Map<WifiSecurity, Int>,
    val standards: Map<String, Int>,
    val widthsMhz: Map<Int, Int>,
    val mcResponders: Int,
    /** Sum of BSS Load station counts; null when no AP reports BSS Load. */
    val reportedClients: Int?,
    val occupancy: Map<WifiBand, BandOccupancy>,
    val yourNetwork: LinkNeighbours?,
)

/** Hidden network: no SSID, an empty one, or (common on hidden APs) one made only of zero bytes. */
fun isHiddenSsid(ssid: String?): Boolean = ssid.isNullOrEmpty() || ssid.all { it == '\u0000' }

/** Counts for the Wi-Fi Stats page. Pass only APs from the newest scan. */
object WifiStats {
    private val CH5_20 = listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 144, 149, 153, 157, 161, 165)

    /** Every 20 MHz channel of a band: 2.4 GHz 1–13 (14 is Japan-only), 5 GHz the 25 usual ones, 6 GHz 1, 5 … 233. */
    fun channels20(band: WifiBand): List<Int> = when (band) {
        WifiBand.GHZ_2_4 -> (1..13).toList()
        WifiBand.GHZ_5 -> CH5_20
        WifiBand.GHZ_6 -> (1..233 step 4).toList()
    }

    fun summarize(aps: List<WifiApReading>, link: WifiLinkReading?, t: Thresholds): WifiStatsSummary {
        val named = aps.filterNot { isHiddenSsid(it.ssid) }
        val bandOf = { ap: WifiApReading -> WifiChannels.bandOf(ap.freqMhz.value.toInt()) }
        return WifiStatsSummary(
            apCount = aps.size,
            networkCount = named.map { it.ssid }.distinct().size,
            hiddenCount = aps.size - named.size,
            apsPerBand = aps.mapNotNull(bandOf).groupingBy { it }.eachCount(),
            multiApSsids = named.groupingBy { it.ssid!! }.eachCount().filterValues { it > 1 },
            signal = aps.groupingBy { t.classify(it.rssiDbm.value.toDouble()) }.eachCount(),
            security = aps.groupingBy { WifiSecurityParser.parse(it.capabilities) }.eachCount(),
            standards = aps.groupingBy { wifiStandardLabel(it.standardCode) }.eachCount(),
            widthsMhz = aps.mapNotNull { WifiChannels.widthMhz(it.channelWidthCode) }.groupingBy { it }.eachCount(),
            mcResponders = aps.count { it.is80211mcResponder },
            reportedClients = aps.mapNotNull { it.bssLoadStationCount }.takeIf { it.isNotEmpty() }?.sum(),
            occupancy = WifiBand.entries.associateWith { band -> occupancy(band, aps.filter { bandOf(it) == band }) },
            yourNetwork = link?.let { neighbours(it, aps) },
        )
    }

    private fun primaryChannel(ap: WifiApReading): Int? = WifiChannels.channelOf(ap.freqMhz.value.toInt())

    private fun occupancy(band: WifiBand, inBand: List<WifiApReading>): BandOccupancy {
        val cands = channels20(band).map { ch ->
            val center = WifiChannels.freqOf(band, ch)
            ChannelCandidate(band, ch, 20, center, WifiChannels.isDfs(center))
        }
        val scores = Congestion.score(inBand, cands)
        val spans = inBand.map { WifiChannels.occupiedSpans(it) }
        val rows = cands.mapIndexed { i, c ->
            val overlapping = inBand.filterIndexed { j, _ -> spans[j].any { it.overlapMhz(c.span) > 0.0 } }
            val primary = inBand.filter { primaryChannel(it) == c.channel }
            val utilPct = primary.mapNotNull { it.bssLoadUtilizationRaw?.let { raw -> BssLoad.pctOf(raw) } }
            ChannelLoad(
                band = band,
                channel = c.channel,
                primaryAps = primary.size,
                overlappingAps = scores[i].apCount,
                strongestDbm = overlapping.maxOfOrNull { it.rssiDbm.value },
                interferenceDbm = scores[i].interferenceDbm,
                meanUtilizationPct = if (utilPct.isEmpty()) null else utilPct.average().roundToInt(),
                utilizationReporters = utilPct.size,
            )
        }
        return BandOccupancy(band, rows)
    }

    private fun neighbours(link: WifiLinkReading, aps: List<WifiApReading>): LinkNeighbours? {
        val freq = link.freqMhz?.value?.toInt() ?: return null
        val band = WifiChannels.bandOf(freq) ?: return null
        val channel = WifiChannels.channelOf(freq) ?: return null
        val own = link.bssid?.let { b -> aps.firstOrNull { it.bssid.equals(b, ignoreCase = true) } }
        val linkSpans = own?.let { WifiChannels.occupiedSpans(it) }
            ?: listOf(FreqSpan(freq - 10.0, freq + 10.0))
        val others = aps.filter { it !== own && (link.bssid == null || !it.bssid.equals(link.bssid, ignoreCase = true)) }
        val overlapping = others.filter { ap ->
            WifiChannels.occupiedSpans(ap).any { s -> linkSpans.any { it.overlapMhz(s) > 0.0 } }
        }
        return LinkNeighbours(
            band = band,
            channel = channel,
            coChannelAps = others.count { WifiChannels.bandOf(it.freqMhz.value.toInt()) == band && primaryChannel(it) == channel },
            overlappingAps = overlapping.size,
            strongestOtherDbm = overlapping.maxOfOrNull { it.rssiDbm.value },
        )
    }
}
