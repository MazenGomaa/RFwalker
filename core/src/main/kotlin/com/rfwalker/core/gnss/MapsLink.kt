package com.rfwalker.core.gnss

import com.rfwalker.core.model.GnssFixReading
import java.util.Locale

/**
 * The Fix page's "Maps link": a Google Maps URL for the best recent GPS fix. "Best" = the smallest horizontal
 * accuracy among fixes no older than [WINDOW_NS]; a fix without an accuracy is used only when no fix has one;
 * ties go to the newer fix. Coordinates use 7 decimals (about 1 cm; more digits would be noise) and `Locale.ROOT`.
 */
object MapsLink {
    const val WINDOW_NS = 10_000_000_000L

    fun best(fixes: Collection<GnssFixReading>, nowNs: Long): GnssFixReading? {
        val fresh = fixes.filter { nowNs - it.fixElapsedNs in 0..WINDOW_NS }
        val withAcc = fresh.filter { it.horizontalAccuracyM != null }
        if (withAcc.isEmpty()) return fresh.maxByOrNull { it.fixElapsedNs }
        return withAcc.sortedWith(compareBy<GnssFixReading> { it.horizontalAccuracyM }.thenByDescending { it.fixElapsedNs }).first()
    }

    fun url(fix: GnssFixReading): String =
        String.format(Locale.ROOT, "https://www.google.com/maps/search/?api=1&query=%.7f,%.7f", fix.latitudeDeg, fix.longitudeDeg)
}
