package com.rfwalker.core.cellular

import com.rfwalker.core.model.DataInfo
import com.rfwalker.core.model.IfaceCounters
import com.rfwalker.core.wifi.TrafficRate
import java.util.Locale

/** Text for the build 11 platform codes. An unknown code shows as "code N", never a guess. */
object CellularInfoLabels {
    private fun code(v: Int) = "code $v"

    fun simState(v: Int): String = when (v) {
        0 -> "unknown"
        1 -> "absent"
        2 -> "PIN required"
        3 -> "PUK required"
        4 -> "network locked"
        5 -> "ready"
        6 -> "not ready"
        7 -> "permanently disabled"
        8 -> "card error"
        9 -> "card restricted"
        else -> code(v)
    }

    fun subscriptionType(v: Int): String = when (v) {
        0 -> "local SIM"
        1 -> "remote SIM"
        else -> code(v)
    }

    fun usageSetting(v: Int): String = when (v) {
        0 -> "unknown"
        1 -> "default"
        2 -> "voice centric"
        3 -> "data centric"
        else -> code(v)
    }

    fun dataRoamingSetting(v: Int): String = when (v) {
        0 -> "not allowed"
        1 -> "allowed"
        else -> code(v)
    }

    private fun capability(v: Int) = when (v) {
        1 -> "voice"
        2 -> "SMS"
        3 -> "data"
        else -> code(v)
    }

    fun serviceCapabilities(v: List<Int>): String = if (v.isEmpty()) "none" else v.joinToString(", ") { capability(it) }

    fun networkSelection(v: Int): String = when (v) {
        0 -> "unknown"
        1 -> "automatic"
        2 -> "manual"
        else -> code(v)
    }

    fun dataState(v: Int): String = when (v) {
        -1 -> "unknown"
        0 -> "disconnected"
        1 -> "connecting"
        2 -> "connected"
        3 -> "suspended"
        4 -> "disconnecting"
        5 -> "handover in progress"
        else -> code(v)
    }

    fun dataActivity(v: Int): String = when (v) {
        0 -> "none"
        1 -> "down"
        2 -> "up"
        3 -> "down and up"
        4 -> "dormant"
        else -> code(v)
    }

    fun callState(v: Int): String = when (v) {
        0 -> "idle"
        1 -> "ringing"
        2 -> "in a call"
        else -> code(v)
    }

    fun phoneType(v: Int): String = when (v) {
        0 -> "none"
        1 -> "GSM"
        2 -> "CDMA"
        3 -> "SIP"
        else -> code(v)
    }

    fun multiSim(v: Int): String = when (v) {
        0 -> "allowed"
        1 -> "not supported by the hardware"
        2 -> "not supported by the carrier"
        else -> code(v)
    }

    private val FEATURES = linkedMapOf(
        "android.hardware.telephony" to "telephony",
        "android.hardware.telephony.radio.access" to "radio access",
        "android.hardware.telephony.subscription" to "subscriptions",
        "android.hardware.telephony.calling" to "calling",
        "android.hardware.telephony.data" to "data",
        "android.hardware.telephony.messaging" to "messaging",
        "android.hardware.telephony.ims" to "IMS (VoLTE / Wi-Fi calling)",
        "android.hardware.telephony.gsm" to "GSM",
        "android.hardware.telephony.cdma" to "CDMA",
        "android.hardware.telephony.euicc" to "eSIM (eUICC)",
        "android.hardware.telephony.euicc.mep" to "eSIM with several profiles (MEP)",
        "android.hardware.telephony.mbms" to "broadcast (MBMS)",
    )

    /** The PackageManager feature names this app asks about, in display order. */
    val featureNames: List<String> get() = FEATURES.keys.toList()

    /** A PackageManager telephony feature name → short text; an unknown name is shown as is. */
    fun feature(name: String): String = FEATURES[name] ?: name

    private val CATEGORIES = listOf(
        1 to "police", 2 to "ambulance", 4 to "fire", 8 to "marine guard", 16 to "mountain rescue",
        32 to "eCall (manual)", 64 to "eCall (automatic)",
    )

    /** `getEmergencyServiceCategories`: a list of category bits; 0 is "unspecified". */
    fun emergencyCategories(v: List<Int>): String {
        if (v.isEmpty() || v.all { it == 0 }) return "unspecified"
        return v.filter { it != 0 }.joinToString(", ") { c -> CATEGORIES.firstOrNull { it.first == c }?.second ?: code(c) }
    }

    private val SOURCES = listOf(1 to "network", 2 to "SIM", 4 to "database", 8 to "modem config", 16 to "default")

    fun emergencySources(v: List<Int>): String =
        if (v.isEmpty()) "none" else v.joinToString(", ") { s -> SOURCES.firstOrNull { it.first == s }?.second ?: code(s) }

    fun emergencyRouting(v: Int): String = when (v) {
        0 -> "unknown"
        1 -> "emergency"
        2 -> "normal call"
        else -> code(v)
    }
}

/** Event-log lines for data and call state changes (measurements change during calls). */
object DataStateEvents {
    fun diff(subscriptionId: Int, old: DataInfo?, new: DataInfo): List<String> {
        if (old == null) return emptyList()
        val sim = "SIM $subscriptionId"
        val out = mutableListOf<String>()
        if (old.dataState != null && new.dataState != null && old.dataState != new.dataState) {
            out += "$sim data ${CellularInfoLabels.dataState(old.dataState)} -> ${CellularInfoLabels.dataState(new.dataState)}"
        }
        if (old.callState != null && new.callState != null && old.callState != new.callState) {
            if (old.callState == 0) out += "$sim call started (${CellularInfoLabels.callState(new.callState)})"
            else if (new.callState == 0) out += "$sim call ended"
        }
        if (old.activeDataSubId != null && new.activeDataSubId != null && old.activeDataSubId != new.activeDataSubId) {
            out += "$sim active data SIM subId ${old.activeDataSubId} -> ${new.activeDataSubId}"
        }
        return out
    }
}

/** One traffic sample (bytes per second) for a 2-minute graph. */
data class TrafficSample(val elapsedNs: Long, val rxBytesPerSec: Double?, val txBytesPerSec: Double?)

/** Turns successive raw counters into rates and keeps the last [windowNs] of them. Nothing is guessed across gaps. */
class TrafficTracker(private val windowNs: Long = 120_000_000_000L) {
    private var last: IfaceCounters? = null
    private var lastNs = 0L
    private val samples = ArrayDeque<TrafficSample>()

    fun add(counters: IfaceCounters, nowNs: Long): TrafficRate? {
        val rate = TrafficRate.between(last, lastNs, counters, nowNs)
        last = counters
        lastNs = nowNs
        rate?.let { samples.addLast(TrafficSample(nowNs, it.rxBytesPerSec, it.txBytesPerSec)) }
        while (samples.isNotEmpty() && nowNs - samples.first().elapsedNs > windowNs) samples.removeFirst()
        return rate
    }

    fun history(): List<TrafficSample> = samples.toList()

    fun clear() { last = null; lastNs = 0L; samples.clear() }
}

internal fun iso(v: String?): String? = v?.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
