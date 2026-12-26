package com.rfwalker.core.ble

/** Names for Bluetooth platform codes (derived; the raw code is kept on the reading). Unknown → "code N". */
object BtLabels {
    private fun code(c: Int) = "code $c"

    /** `BluetoothAdapter.STATE_*`. */
    fun adapterState(code: Int?): String? = code?.let {
        when (it) { 10 -> "off"; 11 -> "turning on"; 12 -> "on"; 13 -> "turning off"; else -> code(it) }
    }

    /** `BluetoothAdapter.SCAN_MODE_*`. */
    fun scanMode(code: Int?): String? = code?.let {
        when (it) { 20 -> "none"; 21 -> "connectable"; 23 -> "connectable + discoverable"; else -> code(it) }
    }

    /** `BluetoothDevice.BOND_*`. */
    fun bondState(code: Int?): String? = code?.let {
        when (it) { 10 -> "none"; 11 -> "bonding"; 12 -> "bonded"; else -> code(it) }
    }

    /** `BluetoothProfile` ids. */
    fun profileName(id: Int): String = when (id) {
        1 -> "Headset"; 2 -> "A2DP"; 7 -> "GATT"; 8 -> "GATT server"; 10 -> "SAP"; 19 -> "HID device"
        21 -> "Hearing aid"; 22 -> "LE Audio"; 25 -> "CSIP set coordinator"; 28 -> "HAP client"
        else -> "profile $id"
    }

    /** `BluetoothProfile.STATE_*`. */
    fun connectionState(code: Int?): String? = code?.let {
        when (it) { 0 -> "disconnected"; 1 -> "connecting"; 2 -> "connected"; 3 -> "disconnecting"; else -> code(it) }
    }

    /** `BluetoothStatusCodes` values returned by the "is…Supported" getters (API 33). */
    fun featureStatus(code: Int?): String? = code?.let {
        when (it) {
            0 -> "success"; 1 -> "Bluetooth not enabled"; 2 -> "not allowed"; 6 -> "missing permission"
            10 -> "supported"; 11 -> "not supported"; 30 -> "not configured"; else -> code(it)
        }
    }

    /** Status of a read / MTU / PHY / RSSI callback (`BluetoothGatt.GATT_*`). */
    fun gattStatus(code: Int?): String? = code?.let {
        when (it) {
            0 -> "success"; 2 -> "read not permitted"; 5 -> "insufficient authentication"
            6 -> "request not supported"; 7 -> "invalid offset"; 8 -> "insufficient authorization"
            13 -> "invalid attribute length"; 15 -> "insufficient encryption"; 143 -> "congested"; 257 -> "failure"
            else -> code(it)
        }
    }

    /** Status of `onConnectionStateChange` (an HCI reason: the same number 8 means something else here). */
    fun connectionStatus(code: Int?): String? = code?.let {
        when (it) {
            0 -> "success"; 8 -> "connection timeout"; 19 -> "remote disconnected"; 22 -> "local host terminated"
            62 -> "failed to establish"; 133 -> "GATT error"; 147 -> "connection timeout"; else -> code(it)
        }
    }

    /** Why an open connection ended. Status 0 is not a "success" there: the link closed without an error. */
    fun disconnectReason(code: Int): String = if (code == 0) "link closed, no error" else connectionStatus(code).orEmpty()

    /** Read statuses that mean the value needs pairing or encryption. The app never pairs by itself. */
    fun needsPairing(status: Int?): Boolean = status == 5 || status == 8 || status == 15

    /** `BluetoothGattCharacteristic.PROPERTY_*` bits → words, lowest bit first. */
    fun charProperties(bits: Int): List<String> = PROPS.filter { (b, _) -> bits and b != 0 }.map { it.second }

    private val PROPS = listOf(
        0x01 to "broadcast", 0x02 to "read", 0x04 to "write no response", 0x08 to "write", 0x10 to "notify",
        0x20 to "indicate", 0x40 to "signed write", 0x80 to "extended",
    )

    /** `BluetoothDevice.PHY_LE_*`. */
    fun phy(code: Int?): String? = AdParser.phyLabel(code)

    /** Android returns this placeholder instead of the phone's own Bluetooth address to apps. */
    fun isHiddenLocalAddress(address: String?): Boolean = address == "02:00:00:00:00:00"
}
