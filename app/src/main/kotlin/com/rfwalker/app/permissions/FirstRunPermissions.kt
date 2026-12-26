package com.rfwalker.app.permissions

import android.Manifest
import android.os.Build

/**
 * The rows of the first-run permissions screen (design 2026-12-03 section 4.0). Asked once, all together; a denial
 * never cuts a feature, each tab keeps its own [Feature] card. Permissions above the running API level are dropped.
 */
enum class FirstRunPermission(
    val title: String,
    val why: String,
    private val all: List<Pair<String, Int>>, // permission to the first SDK level that has it
) {
    LOCATION(
        "Location", "cell, Wi-Fi and GNSS readings",
        listOf(Manifest.permission.ACCESS_FINE_LOCATION to 1, Manifest.permission.ACCESS_COARSE_LOCATION to 1),
    ),
    PHONE("Phone", "your SIMs' signal and cell info", listOf(Manifest.permission.READ_PHONE_STATE to 1)),
    NEARBY(
        "Nearby devices", "Bluetooth and Wi-Fi scans",
        listOf(
            Manifest.permission.BLUETOOTH_SCAN to Build.VERSION_CODES.S,
            Manifest.permission.BLUETOOTH_CONNECT to Build.VERSION_CODES.S,
            Manifest.permission.NEARBY_WIFI_DEVICES to Build.VERSION_CODES.TIRAMISU,
        ),
    ),
    NOTIFICATIONS(
        "Notifications", "shows while a recording runs",
        listOf(Manifest.permission.POST_NOTIFICATIONS to Build.VERSION_CODES.TIRAMISU),
    ),
    PHONE_NUMBER(
        "Phone number", "shown on the SIM page (optional)",
        listOf(Manifest.permission.READ_PHONE_NUMBERS to 1),
    ),
    ;

    fun permissions(sdk: Int = Build.VERSION.SDK_INT): List<String> =
        all.filter { (_, since) -> sdk >= since }.map { it.first }
}

/** Rows that have something to ask on [sdk], in screen order. */
fun visibleRows(sdk: Int = Build.VERSION.SDK_INT): List<FirstRunPermission> =
    FirstRunPermission.entries.filter { it.permissions(sdk).isNotEmpty() }

/** Every permission the screen asks for, distinct, in row order. */
fun firstRunPermissions(sdk: Int = Build.VERSION.SDK_INT): List<String> =
    FirstRunPermission.entries.flatMap { it.permissions(sdk) }.distinct()

/** True when every permission of [row] is in [granted]. */
fun rowGranted(row: FirstRunPermission, sdk: Int, granted: Set<String>): Boolean =
    row.permissions(sdk).all { it in granted }
