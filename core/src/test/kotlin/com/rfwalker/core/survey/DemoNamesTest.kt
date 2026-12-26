package com.rfwalker.core.survey

import org.junit.Assert.assertEquals
import org.junit.Test

class DemoNamesTest {
    @Test fun firstNameIsOne() = assertEquals("Demo session 1", DemoNames.next(emptyList()))

    @Test fun continuesAfterTheHighestNumber() =
        assertEquals("Demo session 4", DemoNames.next(listOf("Demo session 3", "Demo session 1")))

    @Test fun otherNamesAreIgnored() =
        assertEquals("Demo session 1", DemoNames.next(listOf("Demo session x", "Log 21:57", "My Demo session 7")))
}
