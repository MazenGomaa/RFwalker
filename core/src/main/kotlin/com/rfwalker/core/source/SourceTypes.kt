package com.rfwalker.core.source

enum class SourceId { CELLULAR, WIFI, BLE, BT_CLASSIC, GNSS, TINYSA }

/** Who is holding a source (a screen, the recording service). Compared by name. */
@JvmInline
value class SourceOwner(val name: String) {
    init { require(name.isNotBlank()) { "SourceOwner name must not be blank" } }
}

enum class DisabledReason { RADIO_OFF, LOCATION_OFF, NO_SIM, AIRPLANE_MODE, NOT_SUPPORTED }

sealed interface SourceStatus {
    data object Idle : SourceStatus
    data object Running : SourceStatus
    data class Throttled(val nextAllowedAtElapsedMs: Long) : SourceStatus
    data class MissingPermission(val permissions: List<String>) : SourceStatus
    data class Disabled(val reason: DisabledReason) : SourceStatus
    data class Error(val message: String) : SourceStatus
}

/** Marker for one raw reading. Concrete types live in `model`. */
interface Reading

/**
 * A batch of readings from one API callback. Every batch carries when the app received it
 * ([elapsedNs] from SystemClock.elapsedRealtimeNanos, [wallMs]) and, where the API exposes it,
 * when the platform measured it ([measuredElapsedNs]). Stale data matters.
 */
data class ReadingBatch<out T : Reading>(
    val elapsedNs: Long,
    val wallMs: Long,
    val items: List<T>,
    val measuredElapsedNs: Long? = null,
) {
    init {
        require(elapsedNs >= 0) { "elapsedNs must be >= 0, was $elapsedNs" }
        require(wallMs >= 0) { "wallMs must be >= 0, was $wallMs" }
        require(measuredElapsedNs == null || measuredElapsedNs >= 0) { "measuredElapsedNs must be >= 0" }
    }

    /** Age of the platform measurement at receive time, if known. Never negative. */
    val measurementAgeNs: Long? get() = measuredElapsedNs?.let { (elapsedNs - it).coerceAtLeast(0) }
}
