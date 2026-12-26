package com.rfwalker.core.cellular

import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Plmn
import com.rfwalker.core.model.Rat
import com.rfwalker.core.units.Db
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val A = Plmn("602", "01")
private val B = Plmn("602", "02")

private fun cell(
    rat: Rat = Rat.LTE, plmn: Plmn? = A, ci: Long = 1, pci: Int = 10, registered: Boolean = false,
    measured: Long? = null, signal: CellSignal = CellSignal(),
) = CellObservation(
    CellIdentity(rat, plmn?.mcc, plmn?.mnc, 100, ci, pci, 1300),
    signal, registered, measured, "raw",
)

class QualityTest {
    private val t = QualityTable()

    private fun q(kind: MetricKind, v: Double) = t.classify(MetricValue(kind, v))

    @Test fun rsrpClassBoundariesAreInclusiveLowerBounds() {
        assertEquals(Quality.EXCELLENT, q(MetricKind.RSRP, -80.0))
        assertEquals(Quality.GOOD, q(MetricKind.RSRP, -81.0))
        assertEquals(Quality.GOOD, q(MetricKind.RSRP, -90.0))
        assertEquals(Quality.FAIR, q(MetricKind.RSRP, -91.0))
        assertEquals(Quality.FAIR, q(MetricKind.RSRP, -100.0))
        assertEquals(Quality.POOR, q(MetricKind.RSRP, -101.0))
    }

    @Test fun otherMetricsFollowTheSpecTable() {
        assertEquals(Quality.EXCELLENT, q(MetricKind.RSRQ, -10.0))
        assertEquals(Quality.POOR, q(MetricKind.RSRQ, -20.5))
        assertEquals(Quality.EXCELLENT, q(MetricKind.SINR, 20.0))
        assertEquals(Quality.FAIR, q(MetricKind.SINR, 0.0))
        assertEquals(Quality.POOR, q(MetricKind.SINR, -0.1))
        assertEquals(Quality.GOOD, q(MetricKind.GSM_RSSI, -85.0))
        assertEquals(Quality.EXCELLENT, q(MetricKind.RSCP, -75.0))
        assertEquals(Quality.POOR, q(MetricKind.ECNO, -14.5))
    }

    @Test fun thresholdsAreEditable() {
        val custom = t.withThresholds(MetricKind.RSRP, Thresholds(-70.0, -80.0, -90.0))
        assertEquals(Quality.GOOD, custom.classify(MetricValue(MetricKind.RSRP, -80.0)))
        assertEquals(Quality.EXCELLENT, t.classify(MetricValue(MetricKind.RSRP, -80.0)))
    }

    @Test(expected = IllegalArgumentException::class) fun thresholdsMustDecrease() { Thresholds(-90.0, -80.0, -100.0) }

    @Test fun primaryMetricPerRat() {
        val s = CellSignal(
            rsrpDbm = Dbm(-95), rsrqDb = Db(-12.0), sinrDb = Db(8.0), rssiDbm = Dbm(-70), rscpDbm = Dbm(-88), ecNoDb = Db(-9.0),
        )
        assertEquals(MetricValue(MetricKind.NR_RSRP, -95.0), Metrics.primary(Rat.NR, s))
        assertEquals(MetricValue(MetricKind.RSRP, -95.0), Metrics.primary(Rat.LTE, s))
        assertEquals(MetricValue(MetricKind.RSCP, -88.0), Metrics.primary(Rat.UMTS, s))
        assertEquals(MetricValue(MetricKind.GSM_RSSI, -70.0), Metrics.primary(Rat.GSM, s))
        assertNull(Metrics.primary(Rat.LTE, CellSignal(rssiDbm = Dbm(-60))))
    }

    @Test fun secondaryMetricsAndOrder() {
        val s = CellSignal(rsrqDb = Db(-12.0), sinrDb = Db(8.0), ecNoDb = Db(-9.0))
        assertEquals(listOf(MetricValue(MetricKind.NR_SINR, 8.0)), Metrics.secondary(Rat.NR, s))
        assertEquals(
            listOf(MetricValue(MetricKind.RSRQ, -12.0), MetricValue(MetricKind.SINR, 8.0)),
            Metrics.secondary(Rat.LTE, s),
        )
        assertEquals(listOf(MetricValue(MetricKind.ECNO, -9.0)), Metrics.secondary(Rat.UMTS, s))
        assertTrue(Metrics.secondary(Rat.GSM, s).isEmpty())
        assertEquals(listOf(MetricValue(MetricKind.SINR, 8.0)), Metrics.secondary(Rat.LTE, CellSignal(sinrDb = Db(8.0))))
    }
}

class PlatformTest {
    @Test fun unavailableMapsToNull() {
        assertNull(Unavailable.int(Int.MAX_VALUE))
        assertEquals(-95, Unavailable.int(-95))
        assertNull(Unavailable.long(Long.MAX_VALUE))
        assertEquals(0L, Unavailable.long(0))
    }

    @Test fun rssnrNormalization() {
        assertNull(Rssnr.normalize(Int.MAX_VALUE))
        assertEquals(12.0, Rssnr.normalize(12)!!.db.value, 0.0)
        assertFalse(Rssnr.normalize(12)!!.wasTenthsOfDb)
        assertEquals(-20.0, Rssnr.normalize(-20)!!.db.value, 0.0)
        assertEquals(30.0, Rssnr.normalize(30)!!.db.value, 0.0)
        val tenths = Rssnr.normalize(120)!!
        assertEquals(12.0, tenths.db.value, 0.0)
        assertTrue(tenths.wasTenthsOfDb)
        assertNull(Rssnr.normalize(5000))
        assertNull(Rssnr.normalize(-400))
    }

    @Test fun modeLabels() {
        val lte = cell(Rat.LTE, registered = true)
        val nr = cell(Rat.NR, ci = 2, registered = true)
        val umts = cell(Rat.UMTS, registered = true)
        val gsm = cell(Rat.GSM, registered = true)
        assertEquals(ModeLabel.G4, Mode.label(listOf(lte), DisplayOverride.NONE))
        assertEquals(ModeLabel.G4_PLUS, Mode.label(listOf(lte), DisplayOverride.LTE_CA))
        assertEquals(ModeLabel.G4_PLUS, Mode.label(listOf(lte), DisplayOverride.LTE_ADVANCED_PRO))
        assertEquals(ModeLabel.NR_NSA, Mode.label(listOf(lte), DisplayOverride.NR_NSA))
        assertEquals(ModeLabel.NR_NSA, Mode.label(listOf(lte), DisplayOverride.NR_ADVANCED))
        assertEquals(ModeLabel.NR_NSA, Mode.label(listOf(lte, nr), DisplayOverride.NR_NSA))
        assertEquals(ModeLabel.NR_SA, Mode.label(listOf(nr), DisplayOverride.NONE))
        assertEquals(ModeLabel.G3, Mode.label(listOf(umts), DisplayOverride.NONE))
        assertEquals(ModeLabel.G2, Mode.label(listOf(gsm), DisplayOverride.NONE))
        assertNull(Mode.label(emptyList(), DisplayOverride.NONE))
    }

    @Test fun neverShowsFourGPlusFromCellCountAlone() {
        val two = listOf(cell(registered = true), cell(ci = 5, pci = 11, registered = true))
        assertEquals(ModeLabel.G4, Mode.label(two, DisplayOverride.NONE))
    }

    @Test fun unregisteredCellsDoNotSetTheMode() {
        assertNull(Mode.label(listOf(cell(Rat.LTE, registered = false)), DisplayOverride.NR_NSA))
    }
}

class SimAssignmentTest {
    @Test fun differentOperatorsRegisteredCellsGoByPlmn() {
        val a = cell(plmn = A, ci = 1, registered = true)
        val b = cell(plmn = B, ci = 2, registered = true)
        // SIM 1's manager returns both modems' cells; SIM 2 returns only its own.
        val r = SimAssignment.assign(listOf(SimInput(1, A, listOf(a, b)), SimInput(2, B, listOf(b))))
        assertEquals(listOf(a.identity), r.bySubscription.getValue(1).map { it.identity })
        assertEquals(listOf(b.identity), r.bySubscription.getValue(2).map { it.identity })
        assertTrue(r.unassigned.isEmpty())
        assertFalse(r.samePlmnAmbiguity)
    }

    @Test fun neighborGoesToDeliveringSimWhenItsListLooksLikeOneModem() {
        val a = cell(plmn = A, ci = 1, registered = true)
        val nb = cell(plmn = null, ci = 9, pci = 99)
        val r = SimAssignment.assign(listOf(SimInput(1, A, listOf(a, nb)), SimInput(2, B, listOf(cell(plmn = B, ci = 2, registered = true)))))
        assertEquals(setOf(a.identity, nb.identity), r.bySubscription.getValue(1).map { it.identity }.toSet())
        assertTrue(r.unassigned.isEmpty())
    }

    @Test fun neighborIsUnassignedWhenListHasTwoRegisteredLteCells() {
        val a = cell(plmn = A, ci = 1, registered = true)
        val b = cell(plmn = B, ci = 2, pci = 20, registered = true)
        val nb = cell(plmn = null, ci = 9, pci = 99)
        val r = SimAssignment.assign(listOf(SimInput(1, A, listOf(a, b, nb)), SimInput(2, B, emptyList())))
        assertEquals(listOf(nb.identity), r.unassigned.map { it.identity })
    }

    @Test fun neighborIsUnassignedWhenListHasNoRegisteredCell() {
        val nb = cell(plmn = null, ci = 9)
        val r = SimAssignment.assign(listOf(SimInput(1, A, listOf(nb))))
        assertEquals(1, r.unassigned.size)
    }

    @Test fun nsaLteAnchorPlusNrCountsAsOneModem() {
        val lte = cell(Rat.LTE, plmn = A, ci = 1, registered = true)
        val nr = cell(Rat.NR, plmn = A, ci = 7, registered = true)
        val nb = cell(Rat.LTE, plmn = null, ci = 9, pci = 99)
        val input = SimInput(1, A, listOf(lte, nr, nb))
        assertTrue(SimAssignment.looksLikeOneModem(input))
        val r = SimAssignment.assign(listOf(input))
        assertEquals(3, r.bySubscription.getValue(1).size)
    }

    @Test fun samePlmnOnBothSimsFallsBackToOriginAndFlagsAmbiguity() {
        val c1 = cell(plmn = A, ci = 1, registered = true)
        val c2 = cell(plmn = A, ci = 2, pci = 20, registered = true)
        val r = SimAssignment.assign(listOf(SimInput(1, A, listOf(c1)), SimInput(2, A, listOf(c2))))
        assertEquals(listOf(c1.identity), r.bySubscription.getValue(1).map { it.identity })
        assertEquals(listOf(c2.identity), r.bySubscription.getValue(2).map { it.identity })
        assertTrue(r.samePlmnAmbiguity)
    }

    @Test fun samePlmnAndCellInBothListsIsUnassigned() {
        val c1 = cell(plmn = A, ci = 1, registered = true)
        val r = SimAssignment.assign(listOf(SimInput(1, A, listOf(c1)), SimInput(2, A, listOf(c1))))
        assertEquals(1, r.unassigned.size)
        assertTrue(r.samePlmnAmbiguity)
    }

    @Test fun duplicateCellsAreMergedKeepingTheFreshestMeasurement() {
        val old = cell(plmn = A, ci = 1, registered = true, measured = 100, signal = CellSignal(rsrpDbm = Dbm(-100)))
        val new = cell(plmn = A, ci = 1, registered = true, measured = 200, signal = CellSignal(rsrpDbm = Dbm(-90)))
        val r = SimAssignment.assign(listOf(SimInput(1, A, listOf(old)), SimInput(2, B, listOf(new))))
        val got = r.bySubscription.getValue(1).single()
        assertEquals(Dbm(-90), got.signal.rsrpDbm)
    }

    @Test fun registeredCellWithoutPlmnFollowsItsOnlyOrigin() {
        val c = cell(plmn = null, ci = 1, registered = true)
        val r = SimAssignment.assign(listOf(SimInput(1, A, emptyList()), SimInput(2, B, listOf(c))))
        assertEquals(1, r.bySubscription.getValue(2).size)
    }
}

class CellEventsTest {
    private val c1 = cell(ci = 1, pci = 10, registered = true).identity
    private val c2 = cell(ci = 2, pci = 20, registered = true).identity

    private fun st(id: Int = 1, service: Boolean = true, mode: ModeLabel? = ModeLabel.G4, serving: Map<Rat, CellIdentity> = mapOf(Rat.LTE to c1)) =
        SimState(id, service, mode, serving)

    @Test fun noChangeNoEvents() {
        assertTrue(CellEvents.diff(mapOf(1 to st()), mapOf(1 to st())).isEmpty())
    }

    @Test fun handoverWithinARat() {
        val e = CellEvents.diff(mapOf(1 to st()), mapOf(1 to st(serving = mapOf(Rat.LTE to c2))))
        assertEquals(listOf<CellEvent>(CellEvent.Handover(1, Rat.LTE, c1, c2)), e)
    }

    @Test fun bandwidthChangeAloneIsNotAHandover() {
        val wider = c1.copy(bandwidthKhz = 20000, bands = listOf(3))
        assertTrue(CellEvents.diff(mapOf(1 to st()), mapOf(1 to st(serving = mapOf(Rat.LTE to wider)))).isEmpty())
    }

    @Test fun nsaGainedIsAModeChange() {
        val e = CellEvents.diff(mapOf(1 to st()), mapOf(1 to st(mode = ModeLabel.NR_NSA)))
        assertEquals(listOf<CellEvent>(CellEvent.ModeChange(1, ModeLabel.G4, ModeLabel.NR_NSA)), e)
    }

    @Test fun lteToGsmGivesModeChangeAndNoHandover() {
        val gsm = cell(Rat.GSM, registered = true).identity
        val e = CellEvents.diff(mapOf(1 to st()), mapOf(1 to st(mode = ModeLabel.G2, serving = mapOf(Rat.GSM to gsm))))
        assertEquals(listOf<CellEvent>(CellEvent.ModeChange(1, ModeLabel.G4, ModeLabel.G2)), e)
    }

    @Test fun serviceLostAndRegained() {
        val lost = CellEvents.diff(mapOf(1 to st()), mapOf(1 to st(service = false, mode = null, serving = emptyMap())))
        assertEquals(listOf(CellEvent.ServiceLost(1), CellEvent.ModeChange(1, ModeLabel.G4, null)), lost)
        val back = CellEvents.diff(mapOf(1 to st(service = false, mode = null, serving = emptyMap())), mapOf(1 to st()))
        assertEquals(listOf(CellEvent.ServiceRegained(1), CellEvent.ModeChange(1, null, ModeLabel.G4)), back)
    }

    @Test fun simAddedAndRemoved() {
        assertEquals(listOf<CellEvent>(CellEvent.SimAdded(2)), CellEvents.diff(mapOf(1 to st()), mapOf(1 to st(), 2 to st(2))))
        assertEquals(listOf<CellEvent>(CellEvent.SimRemoved(2)), CellEvents.diff(mapOf(1 to st(), 2 to st(2)), mapOf(1 to st())))
    }
}

class HeadlineTest {
    private fun reading(cells: List<CellObservation>, override: DisplayOverride = DisplayOverride.NONE, ss: CellSignal? = null) =
        com.rfwalker.core.model.SimCellReading(
            1, 0, "X", A, true, null, override, cells,
            listOfNotNull(ss?.let { com.rfwalker.core.model.CellSignalLeg(Rat.NR, it) }), null,
        )

    @Test fun nsaUsesSignalStrengthWhenThereIsNoNrCell() {
        val lte = cell(Rat.LTE, registered = true, signal = CellSignal(rsrpDbm = Dbm(-95)))
        val h = reading(listOf(lte), DisplayOverride.NR_NSA, CellSignal(rsrpDbm = Dbm(-88))).headline()!!
        assertEquals(Rat.NR, h.rat)
        assertTrue(h.fromSignalStrength)
        assertNull(h.identity)
        assertEquals(Dbm(-88), h.signal.rsrpDbm)
    }

    @Test fun detailsFallBackToTheLteAnchorInNsa() {
        val anchor = cell(Rat.LTE, registered = true, signal = CellSignal(rsrpDbm = Dbm(-60)))
        val other = cell(Rat.LTE, pci = 99, signal = CellSignal(rsrpDbm = Dbm(-55)))
        val r = reading(listOf(other, anchor), DisplayOverride.NR_NSA, CellSignal(rsrpDbm = Dbm(-65)))
        val d = r.detailsTarget()!!
        assertEquals(anchor.identity, d.identity)
        assertTrue(d.isLteAnchor)
    }

    @Test fun detailsUseTheHeadlineCellWhenItHasIdentity() {
        val lte = cell(Rat.LTE, registered = true, signal = CellSignal(rsrpDbm = Dbm(-95)))
        val d = reading(listOf(lte), DisplayOverride.NONE, null).detailsTarget()!!
        assertEquals(lte.identity, d.identity)
        assertFalse(d.isLteAnchor)
    }

    @Test fun noDetailsWithoutAnyRegisteredCell() {
        val r = reading(listOf(cell(Rat.LTE, registered = false)), DisplayOverride.NR_NSA, CellSignal(rsrpDbm = Dbm(-65)))
        assertNull(r.detailsTarget())
    }

    @Test fun nrCellWinsOverSignalStrength() {
        val nr = cell(Rat.NR, registered = true, signal = CellSignal(rsrpDbm = Dbm(-85)))
        val h = reading(listOf(nr), DisplayOverride.NR_NSA, CellSignal(rsrpDbm = Dbm(-70))).headline()!!
        assertFalse(h.fromSignalStrength)
        assertEquals(Dbm(-85), h.signal.rsrpDbm)
    }

    @Test fun signalStrengthNrIgnoredWhenPhoneShowsNo5g() {
        val lte = cell(Rat.LTE, registered = true, signal = CellSignal(rsrpDbm = Dbm(-95)))
        val h = reading(listOf(lte), DisplayOverride.NONE, CellSignal(rsrpDbm = Dbm(-70))).headline()!!
        assertEquals(Rat.LTE, h.rat)
    }

    @Test fun fallsBackThroughGenerationsAndNullWhenNothingRegistered() {
        assertEquals(Rat.UMTS, reading(listOf(cell(Rat.UMTS, registered = true), cell(Rat.GSM, registered = true))).headline()!!.rat)
        assertNull(reading(listOf(cell(Rat.LTE, registered = false))).headline())
    }
}

class RawDumpTest {
    @Test fun dumpShowsDeliveredCellsAssignmentAndAge() {
        val mine = cell(plmn = A, ci = 1, registered = true, measured = 900_000_000).copy(rawDump = "CellInfoLte:{mine}")
        val other = cell(plmn = B, ci = 2, pci = 20, registered = true).copy(rawDump = "CellInfoLte:{other}")
        val sim1 = com.rfwalker.core.model.SimCellReading(
            1, 0, "Op A", A, true, null, DisplayOverride.NR_NSA, listOf(mine), emptyList(), "SignalStrength:{x}", listOf(mine, other),
        )
        val sim2 = com.rfwalker.core.model.SimCellReading(
            3, 1, "Op B", B, false, null, DisplayOverride.NONE, listOf(other), emptyList(), null, listOf(other),
        )
        val text = RawDump.format(1_700_000_000_000L, 1_000_000_000L, listOf(sim2, sim1), demo = false)
        assertTrue(text.contains("2023-11-14T22:13:20Z"))
        assertTrue(text.contains("===== SIM subId=1 slotIndex=0 ====="))
        assertTrue(text.indexOf("subId=1") < text.indexOf("subId=3 slotIndex=1"))
        assertTrue(text.contains("SignalStrength: SignalStrength:{x}"))
        assertTrue(text.contains("Cells delivered by this SIM's callbacks: 2"))
        assertTrue(text.contains("-> assigned to SIM subId=1; 100 ms old"))
        assertTrue(text.contains("-> assigned to SIM subId=3; age unknown"))
        assertTrue(text.contains("CellInfoLte:{other}"))
        assertTrue(text.contains("SignalStrength: not received yet"))
        assertFalse(text.contains("DEMO MODE"))
    }

    @Test fun demoDumpIsLabelled() {
        assertTrue(RawDump.format(0, 0, emptyList(), demo = true).contains("DEMO MODE"))
    }
}

class ParsedLineTest {
    @Test fun lteLineShowsMaskedFieldsAndTableBand() {
        val c = cell(Rat.LTE, ci = 0x1234567, pci = 77, registered = true).let {
            it.copy(identity = it.identity.copy(channel = 3748, bands = listOf(8)), signal = CellSignal(rsrpDbm = Dbm(-54)))
        }
        val line = RawDump.parsed(c)
        assertTrue(line, line.contains("pci=77"))
        assertTrue(line, line.contains("channel=3748"))
        assertTrue(line, line.contains("eNB=74565 sector=103"))
        assertTrue(line, line.contains("table: band 8 DL 954.8 MHz"))
        assertFalse(line, line.contains("MISMATCH"))
        assertTrue(line, line.contains("rsrp=-54"))
    }

    @Test fun mismatchBetweenReportedAndTableBandIsFlagged() {
        val c = cell(Rat.LTE, registered = true).let { it.copy(identity = it.identity.copy(channel = 3748, bands = listOf(3))) }
        assertTrue(RawDump.parsed(c).contains("MISMATCH"))
    }

    @Test fun unknownChannelAndGsmAmbiguityAreExplicit() {
        val none = cell(Rat.LTE).let { it.copy(identity = it.identity.copy(channel = null)) }
        assertTrue(RawDump.parsed(none).contains("table: none"))
        val gsm = cell(Rat.GSM).let { it.copy(identity = it.identity.copy(channel = 600)) }
        assertTrue(RawDump.parsed(gsm).contains("DCS 1800") && RawDump.parsed(gsm).contains("PCS 1900"))
    }
}

class ChannelLabelsTest {
    private fun id(rat: Rat, ch: Int?, bands: List<Int> = emptyList()) =
        CellIdentity(rat, "602", "01", 1, 1, 1, ch, bands)

    @Test fun lteUsesReportedBandAndTableFrequency() {
        val s = ChannelLabels.summarize(id(Rat.LTE, 3748, listOf(8)))
        assertEquals("B8", s.bandLabel)
        assertEquals(954.8, s.dlMhz!!.value, 1e-6)
        assertEquals("EARFCN", s.channelName)
    }

    @Test fun lteFrequencyIsDroppedWhenTableDisagreesWithReportedBand() {
        val s = ChannelLabels.summarize(id(Rat.LTE, 3748, listOf(3)))
        assertEquals("B3", s.bandLabel)
        assertNull(s.dlMhz)
    }

    @Test fun lteWithoutChannelIsAllDashes() {
        val s = ChannelLabels.summarize(id(Rat.LTE, null, listOf(1)))
        assertEquals("B1", s.bandLabel)
        assertNull(s.channel); assertNull(s.dlMhz)
        assertNull(ChannelLabels.summarize(id(Rat.LTE, null)).bandLabel)
    }

    @Test fun nrBandFromApiOrTable() {
        assertEquals("n78", ChannelLabels.summarize(id(Rat.NR, 632628, listOf(78))).bandLabel)
        assertEquals("n77 / n78", ChannelLabels.summarize(id(Rat.NR, 632628)).bandLabel)
        assertEquals(3489.42, ChannelLabels.summarize(id(Rat.NR, 632628)).dlMhz!!.value, 1e-6)
    }

    @Test fun gsmAmbiguityGivesNoFrequencyWithoutMcc() {
        val amb = ChannelLabels.summarize(CellIdentity(Rat.GSM, null, null, null, null, null, 600, emptyList()))
        assertEquals("DCS 1800 / PCS 1900", amb.bandLabel)
        assertNull(amb.dlMhz)
        // A malformed MCC is not trusted either.
        assertEquals("DCS 1800 / PCS 1900", ChannelLabels.summarize(CellIdentity(Rat.GSM, null, null, null, null, null, 600, emptyList()), "6x2").bandLabel)
    }

    @Test fun gsmDcsOrPcsIsSettledByMcc() {
        // Egypt (602): DCS 1800. The cell's own MCC wins.
        val eg = ChannelLabels.summarize(id(Rat.GSM, 600))
        assertEquals("DCS 1800", eg.bandLabel)
        assertEquals(1822.8, eg.dlMhz!!.value, 1e-6)
        // Neighbour without MCC: the SIM's MCC decides. USA (310) and Brazil (724) use PCS 1900.
        val noMcc = CellIdentity(Rat.GSM, null, null, null, null, null, 600, emptyList())
        assertEquals("DCS 1800", ChannelLabels.summarize(noMcc, "602").bandLabel)
        val us = ChannelLabels.summarize(noMcc, "310")
        assertEquals("PCS 1900", us.bandLabel)
        assertEquals(1947.8, us.dlMhz!!.value, 1e-6)
        assertEquals("PCS 1900", ChannelLabels.summarize(noMcc, "724").bandLabel)
        // 811-885 is DCS only, whatever the MCC says.
        assertEquals("DCS 1800", ChannelLabels.summarize(noMcc.copy(channel = 850), "310").bandLabel)
    }

    @Test fun gsmSingleBandChannels() {
        val single = ChannelLabels.summarize(id(Rat.GSM, 20))
        assertEquals("GSM 900", single.bandLabel)
        assertEquals(939.0, single.dlMhz!!.value, 1e-6)
    }

    @Test fun umtsBandAndFrequency() {
        val s = ChannelLabels.summarize(id(Rat.UMTS, 10700))
        assertEquals("B1", s.bandLabel)
        assertEquals(2140.0, s.dlMhz!!.value, 1e-6)
    }
}

class TimedSeriesTest {
    @Test fun oldPointsFallOutOfTheWindow() {
        val s = TimedSeries(windowNs = 100)
        s.add(0, 1.0); s.add(50, 2.0); s.add(150, 3.0)
        assertEquals(listOf(50L, 150L), s.snapshot().map { it.tNs })
    }

    @Test fun outOfOrderAndTooCloseAreIgnored() {
        val s = TimedSeries(windowNs = 1000, minSpacingNs = 10)
        s.add(100, 1.0); s.add(50, 9.0); s.add(105, 9.0); s.add(110, 2.0)
        assertEquals(listOf(1.0, 2.0), s.snapshot().map { it.value })
    }

    @Test fun clearEmpties() {
        val s = TimedSeries(10); s.add(1, 1.0); s.clear()
        assertTrue(s.snapshot().isEmpty())
    }

    @Test(expected = IllegalArgumentException::class) fun windowMustBePositive() { TimedSeries(0) }
}

class CalibrationTest {
    @Test fun emptyHasNoSummary() { assertNull(Calibration.summarize(emptyList())) }

    @Test fun meanStdDevAndSuggestedOffset() {
        val s = Calibration.summarize(listOf(PairedReading(-54, -50), PairedReading(-58, -50), PairedReading(-52, -50)))!!
        assertEquals(3, s.count)
        assertEquals((4.0 + 8.0 + 2.0) / 3, s.meanDiffDb, 1e-9)
        assertEquals(3.05505, s.stdDevDb, 1e-4)
        assertEquals(5, s.suggestedOffsetDb)
    }

    @Test fun singleReadingHasZeroSpread() {
        assertEquals(0.0, Calibration.summarize(listOf(PairedReading(-60, -62)))!!.stdDevDb, 0.0)
        assertEquals(-2, Calibration.summarize(listOf(PairedReading(-60, -62)))!!.suggestedOffsetDb)
    }

    @Test fun suggestedOffsetIsClamped() {
        assertEquals(15, Calibration.summarize(listOf(PairedReading(-120, -60)))!!.suggestedOffsetDb)
        assertEquals(-15, Calibration.summarize(listOf(PairedReading(-60, -120)))!!.suggestedOffsetDb)
    }
}

class PlausibilityTest {
    @Test fun wcdmaMinus24WithEcNoZeroIsNotPlausible() {
        assertFalse(Plausibility.isPlausible(MetricValue(MetricKind.RSCP, -24.0)))
        assertTrue(Plausibility.isPlausible(MetricValue(MetricKind.RSCP, -25.0)))
        assertTrue(Plausibility.isPlausible(MetricValue(MetricKind.RSCP, -120.0)))
        assertFalse(Plausibility.isPlausible(MetricValue(MetricKind.RSCP, -121.0)))
    }

    @Test fun otherRanges() {
        assertTrue(Plausibility.isPlausible(MetricValue(MetricKind.RSRP, -107.0)))
        assertFalse(Plausibility.isPlausible(MetricValue(MetricKind.RSRP, -30.0)))
        assertFalse(Plausibility.isPlausible(MetricValue(MetricKind.RSRP, -150.0)))
        assertTrue(Plausibility.isPlausible(MetricValue(MetricKind.GSM_RSSI, -113.0)))
        assertFalse(Plausibility.isPlausible(MetricValue(MetricKind.GSM_RSSI, -40.0)))
        assertTrue(Plausibility.isPlausible(MetricValue(MetricKind.ECNO, 0.0)))
        assertTrue(Plausibility.isPlausible(MetricValue(MetricKind.SINR, -3.0)))
    }

    @Test fun rawDumpFlagsPlausibilityAndRoundsFrequencies() {
        val bad = cell(Rat.UMTS).let {
            it.copy(identity = it.identity.copy(channel = 10612), signal = CellSignal(rscpDbm = Dbm(-24), ecNoDb = Db(0.0)))
        }
        val line = RawDump.parsed(bad)
        assertTrue(line, line.contains("RSCP=false"))
        assertTrue(line, line.contains("table: band 1 DL 2122.4 MHz"))
        val gsm = cell(Rat.GSM).let { it.copy(identity = it.identity.copy(channel = 789)) }
        assertFalse(RawDump.parsed(gsm), RawDump.parsed(gsm).contains("0000000"))
    }
}
