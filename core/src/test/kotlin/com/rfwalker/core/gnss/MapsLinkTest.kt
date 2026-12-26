package com.rfwalker.core.gnss

import com.rfwalker.core.model.GnssFixReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapsLinkTest {
    private val s = 1_000_000_000L
    private fun fix(atS: Long, acc: Float?, lat: Double = 30.0444196, lon: Double = 31.2357116) =
        GnssFixReading("gps", lat, lon, fixTimeMs = 0, fixElapsedNs = atS * s, horizontalAccuracyM = acc)

    @Test fun picksTheMostAccurateFreshFix() {
        val fixes = listOf(fix(1, 3.0f), fix(5, 8.0f), fix(9, 4.0f))
        assertEquals(9 * s, MapsLink.best(fixes, 12 * s)!!.fixElapsedNs) // the 3 m fix is 11 s old
        assertEquals(1 * s, MapsLink.best(fixes, 10 * s)!!.fixElapsedNs)
    }

    @Test fun tiesGoToTheNewerFixAndNoAccuracyIsTheLastChoice() {
        assertEquals(6 * s, MapsLink.best(listOf(fix(4, 5f), fix(6, 5f)), 7 * s)!!.fixElapsedNs)
        assertEquals(4 * s, MapsLink.best(listOf(fix(4, 5f), fix(6, null)), 7 * s)!!.fixElapsedNs)
        assertEquals(6 * s, MapsLink.best(listOf(fix(4, null), fix(6, null)), 7 * s)!!.fixElapsedNs)
        assertNull(MapsLink.best(listOf(fix(1, 5f)), 20 * s))
        assertNull(MapsLink.best(emptyList(), 0))
    }

    @Test fun urlHasSevenDecimalsAndDotSeparator() {
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=30.0444196,-31.2357116",
            MapsLink.url(fix(0, 1f, lon = -31.23571164)),
        )
    }
}
