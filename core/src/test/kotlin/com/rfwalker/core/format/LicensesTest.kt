package com.rfwalker.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class LicensesTest {
    @Test
    fun parsesFourFields() {
        val list = Licenses.parse("androidx.room.runtime\tRoom\tApache License 2.0\thttps://developer.android.com/jetpack/androidx/releases/room\n")
        assertEquals(
            listOf(LicenseEntry("androidx.room.runtime", "Room", "Apache License 2.0", "https://developer.android.com/jetpack/androidx/releases/room")),
            list,
        )
    }

    @Test
    fun skipsCommentsAndBlank() {
        val list = Licenses.parse("# key\tname\tlicense\turl\n\n   \na\tA\tL\tu\r\n")
        assertEquals(listOf(LicenseEntry("a", "A", "L", "u")), list)
    }

    @Test
    fun shortLineIgnored() {
        val list = Licenses.parse("a\tA\tL\nb\tB\tL\tu\n")
        assertEquals(listOf("b"), list.map { it.key })
    }
}
