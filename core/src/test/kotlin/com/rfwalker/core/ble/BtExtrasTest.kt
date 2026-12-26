package com.rfwalker.core.ble

import com.rfwalker.core.model.BondedDeviceReading
import com.rfwalker.core.model.BtPhoneInfo
import com.rfwalker.core.model.GattCharReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun u(n: Int) = "0000%04x-0000-1000-8000-00805f9b34fb".format(n)

class BtExtrasTest {
    @Test fun short16ParsesBaseUuidsOnly() {
        assertEquals(0x2A19, GattValues.short16("00002a19-0000-1000-8000-00805f9b34fb"))
        assertNull(GattValues.short16("daf51902-1234-1000-8000-00805f9b34fb"))
    }

    @Test fun autoReadOnlyOpenCharacteristicsWithReadBit() {
        assertTrue(GattValues.autoRead(u(0x180F), u(0x2A19), 0x12))
        assertFalse(GattValues.autoRead(u(0x180F), u(0x2A19), 0x10)) // notify only
        assertTrue(GattValues.autoRead(u(0x180A), u(0x2A50), 0x02)) // any DIS characteristic
        assertFalse(GattValues.autoRead(u(0x1800), u(0x2AA6), 0x02)) // central address resolution: not in table
        assertFalse(GattValues.autoRead("0000fd69-0000-1000-8000-00805f9b34fb", u(0x2A19), 0x02))
    }

    @Test fun decodesKnownValues() {
        assertEquals("87 %", GattValues.decode(u(0x2A19), byteArrayOf(87)))
        assertEquals("-8 dBm", GattValues.decode(u(0x2A07), byteArrayOf(-8)))
        assertEquals("PD-Voyager", GattValues.decode(u(0x2A00), "PD-Voyager".toByteArray()))
        assertEquals(
            "source SIG, vendor Apple, Inc. (0x004C), product 0x2002, version 0x0101",
            GattValues.decode(u(0x2A50), byteArrayOf(1, 0x4C, 0, 2, 0x20, 1, 1)),
        )
        assertEquals(
            "interval 7.50–15.00 ms, latency 0, timeout 2000 ms",
            GattValues.decode(u(0x2A04), byteArrayOf(6, 0, 12, 0, 0, 0, 0xC8.toByte(), 0)),
        )
        assertEquals("Watch (0x00C0)", GattValues.decode(u(0x2A01), byteArrayOf(0xC0.toByte(), 0)))
        assertNull(GattValues.decode("0000ffe1-0000-1000-8000-00805f9b34fb", byteArrayOf(0, 1, 2)))
        assertEquals("hello", GattValues.decode("0000ffe1-0000-1000-8000-00805f9b34fb", "hello".toByteArray()))
        assertNull(GattValues.decode(u(0x2A19), ByteArray(0)))
    }

    @Test fun namesKnownCharacteristicsAndServices() {
        assertEquals("Battery Level (0x2A19)", GattValues.name(u(0x2A19)))
        assertEquals("Battery (0x180F)", GattValues.name(u(0x180F)))
        assertEquals("0000ffe1-0000-1000-8000-00805f9b34fc", GattValues.name("0000ffe1-0000-1000-8000-00805f9b34fc"))
    }

    @Test fun labelsAndUnknownCodes() {
        assertEquals("insufficient authentication", BtLabels.gattStatus(5))
        assertEquals("insufficient authorization", BtLabels.gattStatus(8))
        assertEquals("connection timeout", BtLabels.connectionStatus(8))
        assertEquals("GATT error", BtLabels.connectionStatus(133))
        assertEquals("code 99", BtLabels.gattStatus(99))
        assertTrue(BtLabels.needsPairing(15))
        assertFalse(BtLabels.needsPairing(133))
        assertEquals(listOf("read", "notify"), BtLabels.charProperties(0x12))
        assertEquals("supported", BtLabels.featureStatus(10))
        assertEquals("on", BtLabels.adapterState(12))
        assertEquals("bonded", BtLabels.bondState(12))
        assertEquals("LE Audio", BtLabels.profileName(22))
        assertTrue(BtLabels.isHiddenLocalAddress("02:00:00:00:00:00"))
        assertNull(BtLabels.adapterState(null))
    }

    @Test fun disconnectReasonZeroIsNotSuccess() {
        assertEquals("link closed, no error", BtLabels.disconnectReason(0))
        assertEquals("connection timeout", BtLabels.disconnectReason(8))
        assertEquals("code 99", BtLabels.disconnectReason(99))
    }

    @Test fun charReadingEqualityUsesValueContent() {
        val a = GattCharReading(u(0x180F), 1, u(0x2A19), 2, 0x12, 0, byteArrayOf(5), 0, 1)
        assertEquals(a, a.copy(value = byteArrayOf(5)))
        assertNotEquals(a, a.copy(value = byteArrayOf(6)))
    }

    @Test fun phoneRowsMarkTheHiddenAddressAndMissingValues() {
        val rows = BtExtrasRows.phoneRows(phone()).toMap()
        assertEquals("02:00:00:00:00:00 (Android hides the real address from apps)", rows["Address"])
        assertEquals("on (code 12)", rows["State"])
        assertEquals("—", rows["Discoverable timeout"])
        assertEquals("supported (code 10)", rows["LE Audio"])
        assertEquals("251 bytes", rows["Max advertising data"])
        assertEquals("connected", rows["Profile A2DP"])
    }

    @Test fun bondedRowsLabelEverything() {
        val d = BondedDeviceReading(
            "00:11:22:33:44:55", "Buds", null, 3, 0x0400, 0x0418, 12, 0,
            listOf(u(0x110B)), listOf(2, 1), true, false, null, 0, null,
        )
        val rows = BtExtrasRows.bondedRows(d).toMap()
        assertEquals("\"Buds\"", rows["Name"])
        assertEquals("—", rows["Alias"])
        assertEquals("bonded (code 12)", rows["Bond state"])
        assertEquals("Headset · A2DP", rows["Connected profiles"]) // sorted by profile id
        assertEquals("dual (classic + LE)", rows["Device type"])
        assertEquals("yes", rows["A2DP playing"])
    }

    @Test fun dumpShowsGattValuesContainingPercent() {
        val battery = GattCharReading(u(0x180F), 1, u(0x2A19), 2, 0x12, 0, byteArrayOf(87), 0, 5)
        val g = com.rfwalker.core.model.GattSnapshot(
            address = "AA:BB", phase = com.rfwalker.core.model.GattPhase.CONNECTED,
            services = listOf(com.rfwalker.core.model.GattServiceReading(u(0x180F), 1, true, listOf(battery))),
        )
        val text = BtExtrasRows.dump(phone(), null, g)
        assertTrue(text, text.contains("Battery Level (0x2A19) #2 props=0x12 [read,notify] status=0 value=57 = \"87 %\""))
    }

    private fun phone() = BtPhoneInfo(
        elapsedNs = 0, state = 12, name = "S24", address = "02:00:00:00:00:00", scanMode = 21, discovering = false,
        discoverableTimeoutS = null, le2mPhy = true, leCodedPhy = true, leExtendedAdvertising = true,
        lePeriodicAdvertising = true, leMaxAdvertisingDataBytes = 251, multipleAdvertisement = true,
        offloadedFiltering = true, offloadedScanBatching = true, leAudioCode = 10, leAudioBroadcastSourceCode = 10,
        leAudioBroadcastAssistantCode = 10, maxConnectedAudioDevices = 2,
        profileStates = listOf(2 to 2, 1 to 0), features = listOf("android.hardware.bluetooth_le" to true),
    )
}
