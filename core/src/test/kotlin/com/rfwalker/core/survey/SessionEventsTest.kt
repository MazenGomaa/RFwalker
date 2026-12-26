package com.rfwalker.core.survey

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEventsTest {
    private fun lte(pci: Int, cellId: Long = 77L) =
        CellObservation(CellIdentity(Rat.LTE, "602", "01", 1, cellId, pci, 1300), CellSignal(rsrpDbm = Dbm(-90)), true, null, "raw")

    private fun reading(
        subId: Int = 3, slot: Int = 0, inService: Boolean? = true, pci: Int = 33,
        override: DisplayOverride = DisplayOverride.NONE, nr: Boolean = false, data: DataInfo? = null,
    ) = SimCellReading(
        subId, slot, "we", null, false, inService?.let { ServiceInfo(it, false, "we") }, override,
        if (inService == true) listOf(lte(pci)) else emptyList(),
        if (nr) listOf(CellSignalLeg(Rat.NR, CellSignal(rsrpDbm = Dbm(-100)))) else emptyList(), null, data = data,
    )

    @Test fun firstBatchGivesNoEvents() {
        val t = CellularEventTracker()
        assertTrue(t.next(listOf(reading(), reading(subId = 2, slot = 1))).isEmpty())
    }

    @Test fun serviceLostAndRegained() {
        val t = CellularEventTracker()
        t.next(listOf(reading()))
        val lost = t.next(listOf(reading(inService = false)))
        assertTrue(lost.any { it.type == EventType.SERVICE_LOST && it.detailJson.contains("\"sim\":1") })
        val back = t.next(listOf(reading()))
        assertTrue(back.any { it.type == EventType.SERVICE_REGAINED })
    }

    @Test fun simWithoutServiceInfoDoesNotJoin() {
        val t = CellularEventTracker()
        t.next(listOf(reading(inService = null)))
        assertTrue(t.next(listOf(reading(inService = null))).isEmpty())
    }

    @Test fun handoverCarriesSimNumberNotSubId() {
        val t = CellularEventTracker()
        t.next(listOf(reading(subId = 3, slot = 0, pci = 33)))
        val e = t.next(listOf(reading(subId = 3, slot = 0, pci = 44)))
        val h = e.single { it.type == EventType.HANDOVER }
        assertTrue(h.detailJson, h.detailJson.contains("\"sim\":1"))
        assertTrue(h.detailJson, h.detailJson.contains("\"rat\":\"LTE\""))
        assertTrue(h.detailJson, h.detailJson.contains("\"fromPci\":33"))
        assertTrue(h.detailJson, h.detailJson.contains("\"toPci\":44"))
        assertTrue(h.detailJson, !h.detailJson.contains("\"sim\":3"))
    }

    @Test fun nsaNrOnOffIsModeChangeNotHandover() {
        val t = CellularEventTracker()
        t.next(listOf(reading()))
        val e = t.next(listOf(reading(override = DisplayOverride.NR_NSA, nr = true)))
        assertEquals(listOf(EventType.MODE_CHANGE), e.map { it.type })
        assertTrue(e[0].detailJson, e[0].detailJson.contains("\"to\":\"5G NSA\""))
    }

    @Test fun simJoiningLateIsBaselineNotAnEvent() {
        val t = CellularEventTracker()
        t.next(listOf(reading(inService = null)))               // service not known yet
        val first = t.next(listOf(reading(override = DisplayOverride.NONE)))   // joins: start-up, not "added"
        assertTrue(first.toString(), first.isEmpty())
        val e = t.next(listOf(reading(override = DisplayOverride.NR_NSA, nr = true)))
        assertEquals(listOf(EventType.MODE_CHANGE), e.map { it.type })
    }

    @Test fun firstModeAfterCellsArriveIsNotAChange() {
        val t = CellularEventTracker()
        val noCellsYet = reading().copy(cells = emptyList())
        t.next(listOf(noCellsYet))
        assertTrue(t.next(listOf(noCellsYet)).isEmpty())
        assertTrue(t.next(listOf(reading())).isEmpty()) // mode null -> 4G is start-up of cell info
    }

    @Test fun simBackAfterRemovalIsAdded() {
        val t = CellularEventTracker()
        t.next(listOf(reading(), reading(subId = 2, slot = 1)))
        t.next(listOf(reading()))
        val e = t.next(listOf(reading(), reading(subId = 2, slot = 1)))
        assertEquals(listOf(EventType.SIM_ADDED), e.map { it.type })
    }

    @Test fun simRemovedUsesItsLastSlot() {
        val t = CellularEventTracker()
        t.next(listOf(reading(), reading(subId = 2, slot = 1)))
        val e = t.next(listOf(reading()))
        val r = e.single { it.type == EventType.SIM_REMOVED }
        assertTrue(r.detailJson, r.detailJson.contains("\"sim\":2"))
    }

    @Test fun dataEventsPassThrough() {
        val t = CellularEventTracker()
        t.next(listOf(reading(data = DataInfo(dataState = 0))))
        val e = t.next(listOf(reading(data = DataInfo(dataState = 2))))
        val d = e.single { it.type == EventType.DATA }
        assertTrue(d.detailJson, d.detailJson.contains("\"sim\":1"))
        assertTrue(d.detailJson, d.detailJson.contains("\"text\":\"SIM 3 data"))
    }
}
