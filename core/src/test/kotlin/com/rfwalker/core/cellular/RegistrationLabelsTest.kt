package com.rfwalker.core.cellular

import com.rfwalker.core.model.RegistrationEntry
import com.rfwalker.core.model.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RegistrationLabelsTest {
    @Test fun serviceState() {
        assertEquals("In service", RegistrationLabels.serviceState(0))
        assertEquals("Out of service", RegistrationLabels.serviceState(1))
        assertEquals("Emergency calls only", RegistrationLabels.serviceState(2))
        assertEquals("Radio off", RegistrationLabels.serviceState(3))
        assertEquals("code 9", RegistrationLabels.serviceState(9))
        assertEquals("—", RegistrationLabels.serviceState(null))
    }

    @Test fun domain() {
        assertEquals("unknown", RegistrationLabels.domain(0))
        assertEquals("CS (voice)", RegistrationLabels.domain(1))
        assertEquals("PS (data)", RegistrationLabels.domain(2))
        assertEquals("CS + PS", RegistrationLabels.domain(3))
        assertEquals("code 4", RegistrationLabels.domain(4))
    }

    @Test fun transport() {
        assertEquals("Cellular (WWAN)", RegistrationLabels.transport(1))
        assertEquals("Wi-Fi calling (WLAN)", RegistrationLabels.transport(2))
        assertEquals("code -1", RegistrationLabels.transport(-1))
    }

    @Test fun services() {
        assertEquals("voice, data, SMS, video, emergency, MMS", RegistrationLabels.services(listOf(1, 2, 3, 4, 5, 6)))
        assertEquals("data, code 9", RegistrationLabels.services(listOf(2, 9)))
        assertEquals("none", RegistrationLabels.services(emptyList()))
    }

    @Test fun technology() {
        assertEquals("unknown", RegistrationLabels.technology(0))
        assertEquals("GPRS", RegistrationLabels.technology(1))
        assertEquals("EDGE", RegistrationLabels.technology(2))
        assertEquals("UMTS", RegistrationLabels.technology(3))
        assertEquals("HSDPA", RegistrationLabels.technology(8))
        assertEquals("HSUPA", RegistrationLabels.technology(9))
        assertEquals("HSPA", RegistrationLabels.technology(10))
        assertEquals("LTE", RegistrationLabels.technology(13))
        assertEquals("HSPA+", RegistrationLabels.technology(15))
        assertEquals("GSM", RegistrationLabels.technology(16))
        assertEquals("TD-SCDMA", RegistrationLabels.technology(17))
        assertEquals("IWLAN", RegistrationLabels.technology(18))
        assertEquals("LTE CA", RegistrationLabels.technology(19))
        assertEquals("NR", RegistrationLabels.technology(20))
        assertEquals("code 99", RegistrationLabels.technology(99))
        assertEquals("—", RegistrationLabels.technology(null))
    }

    @Test fun duplex() {
        assertEquals("unknown", RegistrationLabels.duplex(0))
        assertEquals("FDD", RegistrationLabels.duplex(1))
        assertEquals("TDD", RegistrationLabels.duplex(2))
        assertEquals("code 3", RegistrationLabels.duplex(3))
    }

    @Test fun rawValueChecks() {
        assertEquals(1300, ServiceValues.channelNumber(1300))
        assertNull(ServiceValues.channelNumber(-1))
        assertNull(ServiceValues.channelNumber(Int.MAX_VALUE))
        assertEquals(listOf(20000, 10000), ServiceValues.cellBandwidthsKhz(intArrayOf(20000, 0, 10000, Int.MAX_VALUE, -5)))
        assertEquals(emptyList<Int>(), ServiceValues.cellBandwidthsKhz(null))
    }

    @Test fun psAndCsEntriesArePickedByDomainOnWwanFirst() {
        val cs = RegistrationEntry(domain = 1, transport = 1, accessNetworkTech = 13, rawDump = "cs")
        val psWlan = RegistrationEntry(domain = 2, transport = 2, accessNetworkTech = 18, rawDump = "ps-wlan")
        val psWwan = RegistrationEntry(domain = 2, transport = 1, accessNetworkTech = 20, rawDump = "ps-wwan")
        val both = RegistrationEntry(domain = 3, transport = 1, accessNetworkTech = 13, rawDump = "both")
        val sv = ServiceInfo(true, false, null, registrations = listOf(psWlan, cs, psWwan))
        assertEquals(cs, sv.voiceRegistration)
        assertEquals(psWwan, sv.dataRegistration)
        val sv2 = ServiceInfo(true, false, null, registrations = listOf(both))
        assertEquals(both, sv2.voiceRegistration)
        assertEquals(both, sv2.dataRegistration)
        val sv3 = ServiceInfo(true, false, null, registrations = listOf(psWlan))
        assertEquals(psWlan, sv3.dataRegistration)
        assertNull(sv3.voiceRegistration)
    }
}
