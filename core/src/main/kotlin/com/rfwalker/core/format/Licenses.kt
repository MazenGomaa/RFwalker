package com.rfwalker.core.format

/** One row of Settings > About > Licenses. */
data class LicenseEntry(val key: String, val name: String, val license: String, val url: String)

/** Reads `assets/licenses/libraries.tsv`: `key<TAB>name<TAB>license<TAB>url` per line. */
object Licenses {
    /** Blank and `#` lines are skipped; a line with fewer than four fields is ignored. */
    fun parse(tsv: String): List<LicenseEntry> = tsv.lineSequence()
        .map { it.trimEnd('\r') }
        .filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
        .map { it.split('\t') }
        .filter { it.size >= 4 }
        .map { f -> LicenseEntry(f[0].trim(), f[1].trim(), f[2].trim(), f[3].trim()) }
        .toList()
}
