package com.rfwalker.core.wifi

import org.junit.Assert.assertEquals
import org.junit.Test

class SecurityTypeLabelTest {
    @Test fun knownCodes() {
        assertEquals("Open", securityTypeLabel(0))
        assertEquals("WPA2-Personal (PSK)", securityTypeLabel(2))
        assertEquals("WPA3-Personal (SAE)", securityTypeLabel(4))
        assertEquals("Enhanced Open (OWE)", securityTypeLabel(6))
        assertEquals("DPP (Easy Connect)", securityTypeLabel(13))
    }

    @Test fun unknownCodeShowsNumber() {
        assertEquals("type 99", securityTypeLabel(99))
        assertEquals("—", securityTypeLabel(-1))
    }
}
