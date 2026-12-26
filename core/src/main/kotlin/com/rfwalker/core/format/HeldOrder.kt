package com.rfwalker.core.format

/**
 * Row order for a table that re-sorts itself (e.g. GNSS satellites by C/N0 every second). While [hold] is true (a
 * finger is on the table, or was a moment ago) rows keep the [previous] order: known keys stay where they were, new
 * keys go to the end in their sorted order, gone keys drop out. Otherwise [sorted] is used as is (build 20b, F20-6).
 */
object HeldOrder {
    fun <T, K> apply(sorted: List<T>, previous: List<K>, hold: Boolean, key: (T) -> K): List<T> {
        if (!hold || previous.isEmpty()) return sorted
        val rank = previous.withIndex().associate { it.value to it.index }
        val (known, fresh) = sorted.partition { key(it) in rank }
        return known.sortedBy { rank.getValue(key(it)) } + fresh
    }
}
