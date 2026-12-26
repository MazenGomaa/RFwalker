package com.rfwalker.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumberAskTest {
    @Test fun asksOnceWhileNotGranted() {
        assertTrue(shouldAskPhoneNumber(demo = false, asked = false, granted = false))
        assertFalse(shouldAskPhoneNumber(demo = false, asked = true, granted = false))
        assertFalse(shouldAskPhoneNumber(demo = false, asked = false, granted = true))
    }

    @Test fun neverAsksInDemoMode() {
        assertFalse(shouldAskPhoneNumber(demo = true, asked = false, granted = false))
    }
}
