package com.rfwalker.core.ble

import com.rfwalker.core.cellular.Thresholds
import com.rfwalker.core.quality.ThresholdKey
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.BleScanInfo
import com.rfwalker.core.model.ClassicDeviceReading
import com.rfwalker.core.model.ManufacturerData
import com.rfwalker.core.model.ServiceData
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val S = 1_000_000_000L

private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
private fun hexBytes(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

private fun adv(address: String, rssi: Int, ns: Long, name: String? = null, type: Int? = 1, mfr: List<ManufacturerData> = emptyList()) =
    BleAdvReading(address, Dbm(rssi), ns, addressType = type, name = name, manufacturerData = mfr)

class BleBasicsTest {
    private val BT = ThresholdSet.DEFAULTS[ThresholdKey.BLE_RSSI]

    @Test fun addressKindFromTypeAndTopBits() {
        assertEquals(BleAddressKind.PUBLIC, BleAddressKind.of(0, "00:11:22:33:44:55"))
        assertEquals(BleAddressKind.RANDOM_STATIC, BleAddressKind.of(1, "C3:11:22:33:44:55"))
        assertEquals(BleAddressKind.RESOLVABLE, BleAddressKind.of(1, "4A:11:22:33:44:55"))
        assertEquals(BleAddressKind.NON_RESOLVABLE, BleAddressKind.of(1, "1A:11:22:33:44:55"))
        assertEquals(BleAddressKind.RANDOM_RESERVED, BleAddressKind.of(1, "8A:11:22:33:44:55"))
        assertEquals(BleAddressKind.ANONYMOUS, BleAddressKind.of(0xFF, "00:00:00:00:00:00"))
        // Below API 35 there is no type: the bits alone cannot tell public from random.
        assertEquals(BleAddressKind.UNKNOWN, BleAddressKind.of(null, "4A:11:22:33:44:55"))
        assertEquals("rotating", BleAddressKind.RESOLVABLE.label)
    }

    @Test fun qualityClassesAtTheEdges() {
        assertEquals(BleQuality.EXCELLENT, BleQuality.of(-60.0, BT))
        assertEquals(BleQuality.GOOD, BleQuality.of(-60.1, BT))
        assertEquals(BleQuality.GOOD, BleQuality.of(-75.0, BT))
        assertEquals(BleQuality.FAIR, BleQuality.of(-90.0, BT))
        assertEquals(BleQuality.POOR, BleQuality.of(-90.5, BT))
    }

    @Test fun qualityFollowsThresholds() {
        assertEquals(BleQuality.GOOD, BleQuality.of(-65.0, BT))
        assertEquals(BleQuality.EXCELLENT, BleQuality.of(-65.0, Thresholds(-65.0, -75.0, -90.0)))
        assertEquals(BleQuality.POOR, BleQuality.of(-85.0, Thresholds(-60.0, -70.0, -80.0)))
    }

    @Test fun beepGetsFasterWithStrongerSignal() {
        assertEquals(1500L, BeepRate.intervalMs(-110.0))
        assertEquals(1500L, BeepRate.intervalMs(-100.0))
        assertEquals(800L, BeepRate.intervalMs(-70.0))
        assertEquals(100L, BeepRate.intervalMs(-40.0))
        assertEquals(100L, BeepRate.intervalMs(-20.0))
        assertTrue(BeepRate.intervalMs(-60.0) < BeepRate.intervalMs(-80.0))
    }

    @Test fun startBudgetAllowsFivePerThirtySeconds() {
        val b = BleStartBudget()
        repeat(5) { assertTrue(b.canStart(it * S)); b.record(it * S) }
        assertFalse(b.canStart(5 * S))
        assertEquals(30 * S, b.nextAllowedNs(5 * S)) // the first start leaves the window at 30 s
        assertFalse(b.canStart(30 * S - 1))
        assertTrue(b.canStart(30 * S))
        assertEquals(4, b.startsInWindow(30 * S))
        assertEquals(5, b.total)
    }

    @Test(expected = IllegalStateException::class)
    fun recordingOverBudgetIsABug() {
        val b = BleStartBudget(maxStarts = 1)
        b.record(0); b.record(1)
    }
}

class BleAggregatorTest {
    @Test fun emaAlphaPointThreeNextToRaw() {
        val a = BleAggregator()
        a.addAdverts(listOf(adv("AA", -60, 1 * S), adv("AA", -80, 2 * S)))
        val d = a.devices(2 * S).single()
        assertEquals(-80, d.rawRssiDbm)
        assertEquals(-66.0, d.smoothedRssiDbm, 1e-9) // 0.3 × −80 + 0.7 × −60
        assertEquals(2L, d.adverts)
    }

    @Test fun greyAfterThirtySecondsDroppedAfterTwoMinutes() {
        val a = BleAggregator()
        a.addAdverts(listOf(adv("AA", -60, 0)))
        assertFalse(a.devices(30 * S).single().grey)
        assertTrue(a.devices(30 * S + 1).single().grey)
        assertEquals(1, a.devices(120 * S).size)
        assertTrue(a.devices(120 * S + 1).isEmpty())
    }

    @Test fun trackedDeviceIsKeptAndHasHistory() {
        val a = BleAggregator()
        a.tracked = "AA"
        a.addAdverts(listOf(adv("AA", -60, 0), adv("AA", -70, 1 * S), adv("BB", -50, 1 * S)))
        assertEquals(2, a.history(1 * S).size)
        assertEquals(-70, a.history(1 * S).last().rawDbm)
        val later = a.devices(200 * S)
        assertEquals(listOf("AA"), later.map { it.address }) // BB dropped, tracked AA kept (grey)
        assertTrue(later.single().grey)
        a.tracked = "BB"
        assertTrue(a.history(1 * S).isEmpty())
    }

    @Test fun strongestFirstAndRatePerSecond() {
        val a = BleAggregator()
        a.addAdverts((0 until 10).map { adv("AA", -80, it * S / 2) } + adv("BB", -50, 4 * S))
        val list = a.devices(5 * S)
        assertEquals(listOf("BB", "AA"), list.map { it.address })
        assertEquals(2.0, list[1].advertsPerSecond, 0.01) // 10 adverts over 5 s
    }

    @Test fun nameStaysWhenALaterAdvertHasNone() {
        val a = BleAggregator()
        a.addAdverts(listOf(adv("AA", -60, 0, name = "Tag"), adv("AA", -60, 1 * S, name = null)))
        assertEquals("Tag", a.devices(1 * S).single().name)
    }

    @Test fun blankNameCountsAsNoName() {
        val a = BleAggregator()
        a.addAdverts(listOf(adv("AA", -60, 0, name = " ")))
        assertEquals(null, a.devices(0).single().name)
        a.addAdverts(listOf(adv("AA", -60, 1 * S, name = "Tag"), adv("AA", -60, 2 * S, name = "  ")))
        assertEquals("Tag", a.devices(2 * S).single().name)
    }

    @Test fun advertRowsQuoteNamesSoBlankIsVisible() {
        val rows = BleRows.advertRows(adv("AA", -60, 0, name = " ")).toMap()
        assertEquals("\" \"", rows["Advertised name"])
        assertEquals("—", rows["Cached name"])
    }

    @Test fun companiesAreCollectedAndKindFollowsType() {
        val a = BleAggregator()
        a.addAdverts(listOf(adv("4A:00:00:00:00:01", -60, 0, mfr = listOf(ManufacturerData(0x004C, bytes(1))))))
        val d = a.devices(0).single()
        assertEquals(listOf(0x004C), d.companyIds)
        assertEquals(BleAddressKind.RESOLVABLE, d.kind)
    }

    @Test fun classicMergesIntoTheSameEntry() {
        val a = BleAggregator()
        a.addAdverts(listOf(adv("00:11:22:33:44:55", -60, 0, type = 0)))
        a.addClassic(ClassicDeviceReading("00:11:22:33:44:55", "Speaker", Dbm(-70), 0x400, 0x418, 3, 1 * S))
        a.addClassic(ClassicDeviceReading("00:AA:22:33:44:55", null, null, null, null, 1, 1 * S))
        val list = a.devices(1 * S)
        assertEquals(2, list.size)
        val merged = list.first { it.address == "00:11:22:33:44:55" }
        assertTrue(merged.isClassic && merged.isBle)
        assertEquals("Speaker", merged.name)
        val noRssi = list.first { it.address == "00:AA:22:33:44:55" }
        assertTrue(noRssi.smoothedRssiDbm.isInfinite())
    }
}

class CompanyAndAdTest {
    @Test fun companyListLoadsFromResources() {
        assertTrue(CompanyIds.count > 3000)
        assertEquals("Apple, Inc.", CompanyIds.name(0x004C))
        assertEquals("Microsoft", CompanyIds.name(0x0006))
        assertEquals("Apple, Inc. (0x004C)", CompanyIds.label(0x004C))
        assertEquals("0xFFFE", CompanyIds.label(0xFFFE))
    }

    @Test fun companyParserSkipsCommentsAndBadLines() {
        val m = CompanyIds.parse(sequenceOf("# head", "004C\tApple", "bad", "ZZZZ\tx", "0006\t Microsoft "))
        assertEquals(mapOf(0x4C to "Apple", 0x06 to "Microsoft"), m)
    }

    @Test fun splitsStructuresAndStopsAtPadding() {
        val p = AdParser.parse(bytes(0x02, 0x01, 0x06, 0x05, 0x09, 'T'.code, 'a'.code, 'g'.code, '1'.code, 0x00, 0x00, 0x00))
        assertFalse(p.malformed)
        assertEquals(listOf(0x01, 0x09), p.structures.map { it.type })
        assertEquals("Tag1", String(p.structures[1].data))
    }

    @Test fun malformedLengthIsFlagged() {
        val p = AdParser.parse(bytes(0x02, 0x01, 0x06, 0x09, 0xFF, 0x4C))
        assertTrue(p.malformed)
        assertEquals(1, p.structures.size)
        assertEquals(AdParse(emptyList(), false), AdParser.parse(null))
    }

    @Test fun flagsUuidsAppearanceAndPhy() {
        assertEquals("LE general discoverable, BR/EDR not supported", AdParser.flagsLabel(0x06))
        assertEquals("none", AdParser.flagsLabel(0))
        assertEquals("LE limited discoverable, reserved 0x80", AdParser.flagsLabel(0x81))
        assertEquals(0x180F, AdParser.short16("0000180f-0000-1000-8000-00805f9b34fb"))
        assertNull(AdParser.short16("6e400001-b5a3-f393-e0a9-e50e24dcca9e"))
        assertEquals("Battery (0x180F)", AdParser.uuidLabel("0000180F-0000-1000-8000-00805F9B34FB"))
        assertEquals("0xABCD", AdParser.uuidLabel("0000abcd-0000-1000-8000-00805f9b34fb"))
        assertEquals("Watch (0x00C0)", AdParser.appearanceLabel(0x00C0))
        assertEquals("LE Coded", AdParser.phyLabel(3))
        assertEquals("unused", AdParser.phyLabel(0))
        assertEquals("AD type 0x99", AdParser.adTypeName(0x99))
    }

    @Test fun iBeacon() {
        val b = hexBytes("0215" + "E2C56DB5DFFB48D2B060D0F5A71096E0" + "0001" + "0102" + "C5")
        val d = BeaconDecoder.decode(listOf(ManufacturerData(0x004C, b)), emptyList()).single()
        assertEquals("iBeacon", d.format)
        assertEquals("e2c56db5-dffb-48d2-b060-d0f5a71096e0", d.rows[0].second)
        assertEquals("1", d.rows[1].second)
        assertEquals("258", d.rows[2].second)
        assertEquals("-59 dBm", d.rows[3].second)
    }

    @Test fun appleContinuityTypes() {
        val d = BeaconDecoder.apple(ManufacturerData(0x004C, hexBytes("1005031C0B2A18" + "0C02AABB" + "120A01")))!!
        assertEquals("Nearby info", d.rows[0].first)
        assertEquals("0x10, 5 bytes: 031C0B2A18", d.rows[0].second)
        assertEquals("Handoff", d.rows[1].first)
        assertTrue(d.rows[2].first == "Rest")
    }

    @Test fun altBeaconAndMicrosoftAndFastPair() {
        val alt = BeaconDecoder.altBeacon(ManufacturerData(0x0118, hexBytes("BEAC" + "11".repeat(20) + "C1" + "00")))!!
        assertEquals("-63 dBm", alt.rows[1].second)
        assertEquals("Swift Pair", BeaconDecoder.microsoft(ManufacturerData(0x0006, bytes(0x03, 0x00)))!!.rows[0].second)
        val fp = BeaconDecoder.decode(emptyList(), listOf(ServiceData("0000fe2c-0000-1000-8000-00805f9b34fb", bytes(0x00, 0x12, 0x34))))
        assertEquals("0x001234", fp.single().rows[1].second)
    }

    @Test fun eddystoneFrames() {
        val uid = BeaconDecoder.eddystone(hexBytes("00EB" + "0102030405060708090A" + "0B0C0D0E0F10"))!!
        assertEquals("Eddystone-UID", uid.format)
        assertEquals("-21 dBm", uid.rows[0].second)
        assertEquals("0B0C0D0E0F10", uid.rows[2].second)
        val url = BeaconDecoder.eddystone(bytes(0x10, 0xF4, 0x03, 'g'.code, 'o'.code, 'o'.code, '.'.code, 'g'.code, 'l'.code, 0x07))!!
        assertEquals("https://goo.gl.com", url.rows[1].second)
        val tlm = BeaconDecoder.eddystone(hexBytes("2000" + "0BB8" + "1880" + "00000064" + "000003E8"))!!
        assertEquals("3000 mV", tlm.rows[0].second)
        assertEquals("24.50 °C", tlm.rows[1].second)
        assertEquals("100", tlm.rows[2].second)
        assertEquals("100.0 s", tlm.rows[3].second)
        assertNull(BeaconDecoder.eddystone(bytes(0x00, 0x01)))
    }

    @Test fun rowsAndDumpCarryRawAndPlatformText() {
        val raw = bytes(0x02, 0x01, 0x06, 0x03, 0x19, 0xC0, 0x00, 0x04, 0xFF, 0x4C, 0x00, 0x0C)
        val a = BleAdvReading(
            "4A:00:00:00:00:01", Dbm(-61), 5 * S, addressType = 1, advertiseFlags = 6, connectable = true, legacy = false,
            primaryPhy = 1, secondaryPhy = 2, advertisingSid = 255, periodicIntervalUnits = 8, dataStatus = 0,
            txPowerDbm = null, manufacturerData = listOf(ManufacturerData(0x004C, bytes(0x0C))), rawBytes = raw,
            platformText = "ScanResult{device=4A:00:00:00:00:01}",
        )
        val rows = BleRows.advertRows(a).toMap()
        assertEquals("rotating (code 1)", rows["Address type"])
        assertEquals("extended", rows["Advert kind"])
        assertEquals("LE 2M", rows["Secondary PHY"])
        assertEquals("none", rows["Advertising SID"])
        assertEquals("10.00 ms", rows["Periodic interval"])
        assertEquals("—", rows["TX power (extended header)"])
        assertEquals("0C", rows["Manufacturer Apple, Inc. (0x004C)"])
        val ad = BleRows.structureRows(a)
        assertEquals(3, ad.size)
        assertEquals("C000 = Watch (0x00C0)", ad[1].second)
        val dump = BleRows.dump(listOf(a, a.copy(timestampNs = 4 * S)), BleScanInfo(true, 1, 1, 0, null, true, 2))
        assertTrue(dump.contains("ScanResult{device=4A:00:00:00:00:01}"))
        assertTrue(dump.contains("raw: 020106"))
        assertTrue(dump.contains("from 1 devices"))
        assertTrue(dump.contains("startsLast30s=1/5"))
        assertNotNull(dump)
    }
}
