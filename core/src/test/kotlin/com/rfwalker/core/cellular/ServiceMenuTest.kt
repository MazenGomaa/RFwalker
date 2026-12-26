package com.rfwalker.core.cellular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServiceMenuTest {
    @Test fun samsungHasTheSignalInfoCode() {
        assertEquals("*#0011#", ServiceMenu.codeFor("samsung"))
    }

    @Test fun manufacturerMatchIgnoresCaseAndSpaces() {
        assertEquals("*#0011#", ServiceMenu.codeFor("  SAMSUNG "))
    }

    @Test fun otherManufacturersHaveNoCode() {
        listOf("Google", "Xiaomi", "OnePlus", "motorola", "", null).forEach { assertNull(it, ServiceMenu.codeFor(it)) }
    }

    @Test fun dialUriEncodesHashAndLeavesTheLastOneForTheUserToType() {
        // Samsung's dialer runs a secret code when the closing # is typed, not when it is prefilled (seen on the S24).
        assertEquals("tel:*%230011", ServiceMenu.dialUri("*#0011#"))
    }
}
