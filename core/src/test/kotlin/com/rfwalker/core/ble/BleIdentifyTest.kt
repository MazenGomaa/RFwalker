package com.rfwalker.core.ble

import com.rfwalker.core.model.BleAdvReading
import com.rfwalker.core.model.ManufacturerData
import com.rfwalker.core.model.ServiceData
import com.rfwalker.core.units.Dbm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun hex(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
private fun uuid16(u: Int) = "0000%04x-0000-1000-8000-00805f9b34fb".format(u)
private fun adv(
    mfr: List<ManufacturerData> = emptyList(),
    services: List<ServiceData> = emptyList(),
    uuids: List<String> = emptyList(),
    raw: ByteArray? = null,
) = BleAdvReading("4A:00:00:00:00:01", Dbm(-70), 1, addressType = 1, manufacturerData = mfr, serviceData = services, serviceUuids = uuids, rawBytes = raw)

class Uuid16NamesTest {
    @Test fun tableLoadsServicesAndMembers() {
        assertTrue(Uuid16Names.count > 700)
        assertEquals(Uuid16Names.Entry("Google LLC", member = true), Uuid16Names.of(0xFEF3))
        assertEquals(Uuid16Names.Entry("Battery", member = false), Uuid16Names.of(0x180F))
        assertNull(Uuid16Names.of(0xABCD))
    }

    @Test fun parserSkipsCommentsAndBadLines() {
        val m = Uuid16Names.parse(sequenceOf("# head", "FEF3\tM\tGoogle LLC", "bad", "ZZZZ\tS\tx", "180F\tS\t Battery ", "1234\tS\t"))
        assertEquals(mapOf(0xFEF3 to Uuid16Names.Entry("Google LLC", true), 0x180F to Uuid16Names.Entry("Battery", false)), m)
    }

    @Test fun uuidLabelUsesTheTable() {
        assertEquals("Google LLC UUID (0xFEF3)", AdParser.uuidLabel(uuid16(0xFEF3)))
        assertEquals("Google Fast Pair (0xFE2C)", AdParser.uuidLabel(uuid16(0xFE2C)))
        assertEquals("Heart Rate (0x180D)", AdParser.uuidLabel(uuid16(0x180D)))
    }
}

class BleIdentifyTest {
    @Test fun s24DumpDeviceWithOnlyAGoogleServiceUuid() {
        // The nameless device from the owner's build 15 dump (2026-11-05): service UUID + service data 0xFEF3 only.
        val a = adv(services = listOf(ServiceData(uuid16(0xFEF3), hex("4A1723"))), uuids = listOf(uuid16(0xFEF3)))
        val id = BleIdentify.of(a, emptyList(), null)!!
        assertEquals("Google LLC (0xFEF3)", id.label)
        assertEquals("service UUID 0xFEF3 assigned to Google LLC", id.basis)
    }

    @Test fun appleContinuityTypeBeatsTheCompanyName() {
        val a = adv(mfr = listOf(ManufacturerData(0x004C, hex("1005031C0B2A18"))))
        assertEquals("Apple · Nearby info", BleIdentify.of(a, listOf(0x004C), null)!!.label)
        val unknown = adv(mfr = listOf(ManufacturerData(0x004C, hex("7F00"))))
        assertEquals("Apple device", BleIdentify.of(unknown, listOf(0x004C), null)!!.label)
    }

    @Test fun iBeaconMicrosoftFastPairEddystone() {
        val ib = adv(mfr = listOf(ManufacturerData(0x004C, hex("0215" + "11".repeat(16) + "00010002C5"))))
        assertEquals("iBeacon", BleIdentify.of(ib, listOf(0x004C), null)!!.label)
        val swift = adv(mfr = listOf(ManufacturerData(0x0006, hex("0300"))))
        assertEquals("Microsoft Swift Pair", BleIdentify.of(swift, listOf(0x0006), null)!!.label)
        val cdp = adv(mfr = listOf(ManufacturerData(0x0006, hex("0109"))))
        assertEquals("Windows device", BleIdentify.of(cdp, listOf(0x0006), null)!!.label)
        val fp = adv(services = listOf(ServiceData(uuid16(0xFE2C), hex("001234"))))
        assertEquals("Google Fast Pair", BleIdentify.of(fp, emptyList(), null)!!.label)
        val ed = adv(services = listOf(ServiceData(uuid16(0xFEAA), hex("00EB" + "01".repeat(16)))))
        assertEquals("Eddystone-UID", BleIdentify.of(ed, emptyList(), null)!!.label)
    }

    @Test fun appearancePlusCompany() {
        // Appearance 0x00C0 = Watch, manufacturer data from Samsung (0x0075).
        val raw = hex("0319C000" + "04FF750001")
        val a = adv(mfr = listOf(ManufacturerData(0x0075, hex("01"))), raw = raw)
        val id = BleIdentify.of(a, listOf(0x0075), null)!!
        assertTrue(id.label, id.label.startsWith("Watch · Samsung"))
        assertEquals("Appearance 0x00C0, company ID 0x0075", id.basis)
    }

    @Test fun sigServiceAndCompanyFallbacks() {
        val hr = adv(uuids = listOf(uuid16(0x180D)))
        assertEquals("Heart Rate service", BleIdentify.of(hr, emptyList(), null)!!.label)
        val co = adv(mfr = listOf(ManufacturerData(0x0075, hex("01"))))
        assertTrue(BleIdentify.of(co, listOf(0x0075), null)!!.label.startsWith("Samsung"))
        assertEquals("company 0xFFFE", BleIdentify.of(adv(), listOf(0xFFFE), null)!!.label)
    }

    @Test fun classicMajorClassAndNothing() {
        assertEquals("Audio/video device", BleIdentify.of(null, emptyList(), 0x0400)!!.label)
        assertNull(BleIdentify.of(adv(), emptyList(), null))
        assertNull(BleIdentify.of(null, emptyList(), 0x1F00))
    }
}

class BleFreshnessTest {
    @Test fun staleAfterFiveSeconds() {
        val s = 1_000_000_000L
        assertFalse(BleFreshness.isStale(10 * s, 5 * s))
        assertTrue(BleFreshness.isStale(10 * s + 1, 5 * s))
    }
}
