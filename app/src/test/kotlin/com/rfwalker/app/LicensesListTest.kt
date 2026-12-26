package com.rfwalker.app

import com.rfwalker.core.format.Licenses
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Settings > About lists every library the app ships; this keeps libraries.tsv in step with the build files. */
class LicensesListTest {
    // Unit tests run with the module folder (app/) as working directory.
    private val keys = Licenses.parse(File("src/main/assets/licenses/libraries.tsv").readText()).map { it.key }.toSet()

    private fun runtimeAliases(file: String): Set<String> =
        Regex("""(?:implementation|api)\(libs\.([\w.]+)\)""").findAll(File(file).readText()).map { it.groupValues[1] }.toSet()

    @Test
    fun everyRuntimeDependencyListed() {
        val aliases = runtimeAliases("build.gradle.kts") + runtimeAliases("../core/build.gradle.kts")
        assertTrue("no aliases found", aliases.isNotEmpty())
        val missing = aliases - keys
        assertTrue("missing in libraries.tsv: $missing", missing.isEmpty())
    }

    @Test
    fun fontAndDataListed() {
        val missing = setOf("font.ibm-plex-sans", "data.ieee-oui", "data.bt-sig-numbers") - keys
        assertTrue("missing in libraries.tsv: $missing", missing.isEmpty())
    }
}
