package com.rfwalker.app.permissions

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunPermissionsTest {
    private val newOnes = listOf(
        Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.POST_NOTIFICATIONS,
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
    )

    @Test fun filteredByApiLevel() {
        val p30 = firstRunPermissions(30)
        newOnes.forEach { assertFalse(it, it in p30) }
        val p33 = firstRunPermissions(33)
        assertEquals(8, p33.size)
        assertEquals(p33.size, p33.toSet().size)
        newOnes.forEach { assertTrue(it, it in p33) }
        // Rows with nothing to ask on this level are not shown.
        assertFalse(FirstRunPermission.NOTIFICATIONS in visibleRows(30))
        assertTrue(FirstRunPermission.NOTIFICATIONS in visibleRows(33))
    }

    @Test fun rowOrder() {
        val rows = visibleRows(34)
        assertEquals(FirstRunPermission.LOCATION, rows.first())
        assertEquals(FirstRunPermission.PHONE_NUMBER, rows.last())
        assertEquals(Manifest.permission.ACCESS_FINE_LOCATION, firstRunPermissions(34).first())
    }

    @Test fun coversEveryTabPermission() {
        for (sdk in 30..36) {
            val asked = firstRunPermissions(sdk).toSet()
            Feature.entries.flatMap { it.permissions(sdk) }.forEach { assertTrue("$it on $sdk", it in asked) }
        }
    }

    @Test fun resultRowsAfterDenial() {
        val granted = setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(rowGranted(FirstRunPermission.LOCATION, 34, granted))
        assertFalse(rowGranted(FirstRunPermission.PHONE, 34, granted))
        // Only one of the nearby-devices permissions granted → the row is not granted.
        assertFalse(rowGranted(FirstRunPermission.NEARBY, 34, setOf(Manifest.permission.BLUETOOTH_SCAN)))
    }
}
