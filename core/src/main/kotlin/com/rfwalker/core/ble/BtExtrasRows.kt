package com.rfwalker.core.ble

import com.rfwalker.core.format.MISSING
import com.rfwalker.core.model.BondedDeviceReading
import com.rfwalker.core.model.BtPhoneInfo
import com.rfwalker.core.model.GattSnapshot
import com.rfwalker.core.model.PairedSnapshot

/** Label/value rows for the Phone, Paired and Connect pages and the raw dump. Missing values are "—". */
object BtExtrasRows {
    private fun yn(v: Boolean?) = when (v) { null -> MISSING; true -> "yes"; false -> "no" }
    private fun withCode(label: String?, code: Int?) = if (code == null) MISSING else "$label (code $code)"

    /** Phone page groups: Adapter, LE capabilities, LE Audio, Profiles, Features. */
    fun phoneGroups(p: BtPhoneInfo): List<Pair<String, List<Pair<String, String>>>> = listOf(
        "Adapter" to listOf(
            "State" to withCode(BtLabels.adapterState(p.state), p.state),
            "Name" to BleRows.quoted(p.name),
            "Address" to (p.address?.let { if (BtLabels.isHiddenLocalAddress(it)) "$it (Android hides the real address from apps)" else it } ?: MISSING),
            "Scan mode" to withCode(BtLabels.scanMode(p.scanMode), p.scanMode),
            "Discovering" to yn(p.discovering),
            "Discoverable timeout" to (p.discoverableTimeoutS?.let { "$it s" } ?: MISSING),
        ),
        "LE capabilities" to listOf(
            "LE 2M PHY" to yn(p.le2mPhy),
            "LE Coded PHY" to yn(p.leCodedPhy),
            "Extended advertising" to yn(p.leExtendedAdvertising),
            "Periodic advertising" to yn(p.lePeriodicAdvertising),
            "Max advertising data" to (p.leMaxAdvertisingDataBytes?.let { "$it bytes" } ?: MISSING),
            "Multiple advertisement" to yn(p.multipleAdvertisement),
            "Offloaded filtering" to yn(p.offloadedFiltering),
            "Offloaded scan batching" to yn(p.offloadedScanBatching),
        ),
        "LE Audio" to listOf(
            "LE Audio" to withCode(BtLabels.featureStatus(p.leAudioCode), p.leAudioCode),
            "LE Audio broadcast source" to withCode(BtLabels.featureStatus(p.leAudioBroadcastSourceCode), p.leAudioBroadcastSourceCode),
            "LE Audio broadcast assistant" to withCode(BtLabels.featureStatus(p.leAudioBroadcastAssistantCode), p.leAudioBroadcastAssistantCode),
            "Max connected audio devices" to (p.maxConnectedAudioDevices?.toString() ?: MISSING),
        ),
        "Profiles" to p.profileStates.map { (id, st) -> "Profile ${BtLabels.profileName(id)}" to (BtLabels.connectionState(st) ?: MISSING) },
        "Features" to p.features.map { (name, has) -> name.removePrefix("android.hardware.").removePrefix("android.software.") to yn(has) },
    )

    fun phoneRows(p: BtPhoneInfo): List<Pair<String, String>> = phoneGroups(p).flatMap { it.second }

    fun bondedRows(d: BondedDeviceReading): List<Pair<String, String>> = listOf(
        "Name" to BleRows.quoted(d.name),
        "Alias" to BleRows.quoted(d.alias),
        "Address" to d.address,
        "Device type" to (AdParser.deviceTypeLabel(d.type) ?: MISSING),
        "Class" to (d.majorClass?.let { m ->
            (BleIdentify.majorClassLabel(m) ?: "major 0x%04X".format(m)) + (d.deviceClass?.let { " · device class 0x%04X".format(it) } ?: "")
        } ?: MISSING),
        "Bond state" to withCode(BtLabels.bondState(d.bondState), d.bondState),
        "Address type" to (d.addressType?.let { when (it) { 0 -> "public (code 0)"; 1 -> "random (code 1)"; else -> "code $it" } } ?: MISSING),
        "Connected profiles" to d.connectedProfiles.sorted().joinToString(" · ") { BtLabels.profileName(it) }.ifEmpty { "none" },
        "A2DP playing" to yn(d.a2dpPlaying),
        "Headset audio" to yn(d.headsetAudioConnected),
        "LE Audio group" to (d.leAudioGroupId?.toString() ?: MISSING),
        "Services (cached)" to d.uuids.joinToString(" · ") { AdParser.uuidLabel(it) }.ifEmpty { MISSING },
    )

    fun gattHeaderRows(g: GattSnapshot): List<Pair<String, String>> = listOf(
        "State" to g.phase.name.lowercase(),
        "Last status" to (g.lastStatus?.let { "${BtLabels.connectionStatus(it)} (code $it)" } ?: MISSING),
        "Connected RSSI" to (g.rssiDbm?.let { "${it.value} dBm" } ?: MISSING),
        "MTU" to (g.mtuBytes?.let { "$it bytes" } ?: MISSING),
        "TX PHY" to (BtLabels.phy(g.txPhy) ?: MISSING),
        "RX PHY" to (BtLabels.phy(g.rxPhy) ?: MISSING),
        "Services" to g.services.size.toString(),
    )

    /** Raw dump text for the Bluetooth chip: phone info, paired devices, the last GATT snapshot. */
    fun dump(phone: BtPhoneInfo?, paired: PairedSnapshot?, gatt: GattSnapshot?): String = buildString {
        appendLine()
        appendLine("This phone's Bluetooth:")
        if (phone == null) appendLine("  (not read)") else phoneRows(phone).forEach { (k, v) -> appendLine("  $k: $v") }
        appendLine()
        appendLine("Paired devices: ${paired?.devices?.size ?: "(not read)"}")
        paired?.let { p ->
            appendLine("  A2DP codecs: ${p.a2dpCodecs?.joinToString(" · ") ?: MISSING}")
            appendLine("  Headset noise reduction: ${yn(p.headsetNoiseReduction)}  voice recognition: ${yn(p.headsetVoiceRecognition)}")
            for (d in p.devices) {
                appendLine("  ${d.address}")
                d.platformText?.let { appendLine("    platform: $it") }
                bondedRows(d).forEach { (k, v) -> appendLine("    $k: $v") }
            }
        }
        appendLine()
        val g = gatt
        if (g?.address == null) { appendLine("GATT: none"); return@buildString }
        appendLine("GATT ${g.address}: ${g.message ?: ""}")
        gattHeaderRows(g).forEach { (k, v) -> appendLine("  $k: $v") }
        for (s in g.services) {
            appendLine("  Service ${GattValues.name(s.uuid)} #${s.instance} ${if (s.primary) "primary" else "secondary"}")
            for (c in s.characteristics) {
                val v = c.value?.let { AdParser.hex(it) + (GattValues.decode(c.uuid, it)?.let { d -> " = \"$d\"" } ?: "") } ?: MISSING
                // Only the property byte goes through format(): decoded values may contain '%' ("87 %").
                val props = "0x%02X".format(c.properties)
                appendLine("    ${GattValues.name(c.uuid)} #${c.instance} props=$props [${BtLabels.charProperties(c.properties).joinToString(",")}] status=${c.readStatus ?: "-"} value=$v")
            }
        }
    }
}
