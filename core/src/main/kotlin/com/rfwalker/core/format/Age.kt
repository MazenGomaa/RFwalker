package com.rfwalker.core.format

/** A reading older than this shows its age in the UI (docs/10-ui.md). */
const val STALE_AFTER_MS: Long = 5_000L

/** Shown wherever a value is unavailable. Never estimate or fake a radio value. */
const val MISSING: String = "—"

/**
 * Age label for a reading, or null while it is fresh (age <= 5 s).
 * 12 s -> "12 s ago", 125 s -> "2 min ago". A negative age counts as fresh.
 */
fun staleAgeLabel(ageMs: Long): String? = when {
    ageMs <= STALE_AFTER_MS -> null
    ageMs < 60_000L -> "${ageMs / 1000} s ago"
    ageMs < 3_600_000L -> "${ageMs / 60_000} min ago"
    else -> "${ageMs / 3_600_000} h ago"
}
