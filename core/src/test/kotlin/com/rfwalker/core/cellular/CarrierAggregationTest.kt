package com.rfwalker.core.cellular

import com.rfwalker.core.cellular.CarrierAggregation.Evidence
import com.rfwalker.core.cellular.CarrierAggregation.Role
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarrierAggregationTest {
    private fun cell(
        rat: Rat = Rat.LTE, channel: Int = 1300, pci: Int = 10, registered: Boolean = false, status: Int? = null,
        bands: List<Int> = emptyList(), bwKhz: Int? = null,
    ) = CellObservation(
        CellIdentity(rat, "602", "01", 100, 1, pci, channel, bands, bwKhz),
        CellSignal(), registered, null, "raw", status,
    )

    private fun service(vararg bw: Int) = ServiceInfo(true, false, null, cellBandwidthsKhz = bw.toList())

    @Test fun noCaWhenOnlyAPrimary() {
        val v = CarrierAggregation.view(listOf(cell(registered = true, status = 1)), service(20000), DisplayOverride.NONE)
        assertTrue(v.evidence.isEmpty())
        assertFalse(v.isCa)
        assertEquals(1, v.components.size)
        assertEquals(Role.PRIMARY, v.components[0].role)
        assertEquals(3, v.components[0].band) // EARFCN 1300 = B3 from the table
        assertEquals(20000, v.components[0].bandwidthKhz) // one bandwidth, one component: paired
        assertEquals(20000, v.totalBandwidthKhz)
        assertEquals(ModeLabel.G4, Mode.label(listOf(cell(registered = true, status = 1)), DisplayOverride.NONE, v))
    }

    @Test fun overrideOnly() {
        val cells = listOf(cell(registered = true))
        val v = CarrierAggregation.view(cells, null, DisplayOverride.LTE_CA)
        assertEquals(setOf(Evidence.OVERRIDE), v.evidence)
        assertEquals(1, v.components.size) // registered cell without a status counts as primary
        assertNull(v.totalBandwidthKhz)
        assertEquals(ModeLabel.G4_PLUS, Mode.label(cells, DisplayOverride.LTE_CA, v))
    }

    @Test fun secondaryCellOnly() {
        val cells = listOf(
            cell(channel = 1300, registered = true, status = 1),
            cell(channel = 300, pci = 20, status = 2),
            cell(channel = 6300, pci = 30, status = 0),
        )
        val v = CarrierAggregation.view(cells, null, DisplayOverride.NONE)
        assertEquals(setOf(Evidence.SECONDARY_CELL), v.evidence)
        assertEquals(listOf(Role.PRIMARY, Role.SECONDARY), v.components.map { it.role })
        assertEquals(listOf(3, 1), v.components.map { it.band })
        assertEquals(ModeLabel.G4_PLUS, Mode.label(cells, DisplayOverride.NONE, v))
    }

    @Test fun bandwidthsOnly() {
        val cells = listOf(cell(registered = true, status = 1))
        val v = CarrierAggregation.view(cells, service(20000, 10000), DisplayOverride.NONE)
        assertEquals(setOf(Evidence.BANDWIDTHS), v.evidence)
        assertNull(v.components.single().bandwidthKhz) // 2 bandwidths, 1 cell: not paired, never guessed
        assertEquals(listOf(20000, 10000), v.unpairedBandwidthsKhz)
        assertEquals(30000, v.totalBandwidthKhz)
        assertEquals(ModeLabel.G4_PLUS, Mode.label(cells, DisplayOverride.NONE, v))
    }

    @Test fun matchingCountsPairBandwidthsInOrder() {
        val cells = listOf(
            cell(channel = 300, pci = 20, status = 2),
            cell(channel = 1300, registered = true, status = 1),
        )
        val v = CarrierAggregation.view(cells, service(20000, 10000), DisplayOverride.LTE_CA)
        assertEquals(setOf(Evidence.OVERRIDE, Evidence.SECONDARY_CELL, Evidence.BANDWIDTHS), v.evidence)
        assertEquals(listOf(1300, 300), v.components.map { it.channel }) // primary first
        assertEquals(listOf(20000, 10000), v.components.map { it.bandwidthKhz })
        assertTrue(v.unpairedBandwidthsKhz.isEmpty())
        assertEquals(30000, v.totalBandwidthKhz)
    }

    @Test fun mismatchedCountsListBandwidthsSeparately() {
        val cells = listOf(
            cell(channel = 1300, registered = true, status = 1),
            cell(channel = 300, pci = 20, status = 2),
        )
        val v = CarrierAggregation.view(cells, service(20000, 10000, 5000), DisplayOverride.NONE)
        assertEquals(listOf<Int?>(null, null), v.components.map { it.bandwidthKhz })
        assertEquals(listOf(20000, 10000, 5000), v.unpairedBandwidthsKhz)
        assertEquals(35000, v.totalBandwidthKhz)
    }

    @Test fun cellsOwnBandwidthIsKeptWhenNotPaired() {
        val cells = listOf(cell(registered = true, status = 1, bwKhz = 15000))
        val v = CarrierAggregation.view(cells, null, DisplayOverride.NONE)
        assertEquals(15000, v.components.single().bandwidthKhz)
        assertEquals(15000, v.totalBandwidthKhz)
    }

    @Test fun nsaNrLegIsNotLteCa() {
        val cells = listOf(
            cell(channel = 1300, registered = true, status = 1),
            cell(rat = Rat.NR, channel = 636666, pci = 50, status = 2, bands = listOf(78)),
        )
        val v = CarrierAggregation.view(cells, service(20000, 100000), DisplayOverride.NR_NSA)
        assertTrue(v.evidence.isEmpty())
        assertEquals(1, v.components.size)
        assertEquals(listOf(20000, 100000), v.unpairedBandwidthsKhz) // bandwidths in NSA may include the NR carrier
        assertNull(v.totalBandwidthKhz)
        assertEquals(ModeLabel.NR_NSA, Mode.label(cells, DisplayOverride.NR_NSA, v))
    }

    @Test fun nrSaCarrierAggregationCountsNrSecondaries() {
        val cells = listOf(
            cell(rat = Rat.NR, channel = 636666, registered = true, status = 1, bands = listOf(78)),
            cell(rat = Rat.NR, channel = 158200, pci = 51, status = 2, bands = listOf(28)),
        )
        val v = CarrierAggregation.view(cells, null, DisplayOverride.NONE)
        assertEquals(setOf(Evidence.SECONDARY_CELL), v.evidence)
        assertEquals(listOf(78, 28), v.components.map { it.band })
        assertEquals(ModeLabel.NR_SA, Mode.label(cells, DisplayOverride.NONE, v)) // no "5G+" label invented
    }

    @Test fun nothingRegisteredGivesNoComponents() {
        val v = CarrierAggregation.view(listOf(cell()), null, DisplayOverride.NONE)
        assertTrue(v.components.isEmpty())
        assertFalse(v.isCa)
    }
}
