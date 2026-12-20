package dev.marzahn.conventions.gradle

import java.net.URL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class SharedDetektConfigTest {
    @Test
    fun `the shared detekt config is valid YAML with no duplicate keys`() {
        val entries = parsedConfig()
        assertTrue(entries.isNotEmpty(), "The shared detekt config must not be empty.")
    }

    @Test
    fun `the shared detekt config enables SwallowedException`() {
        val exceptions = assertIs<Map<*, *>>(
            parsedConfig()["exceptions"],
            "The shared detekt config is missing the exceptions section.",
        )
        val swallowedException = assertIs<Map<*, *>>(
            exceptions["SwallowedException"],
            "The shared detekt config is missing exceptions.SwallowedException.",
        )
        assertEquals(
            true,
            swallowedException["active"],
            "exceptions.SwallowedException must be active in the shared detekt config.",
        )
    }

    @Test
    fun `the shared detekt config has no duplicate top-level keys`() {
        val duplicates = duplicateTopLevelKeys(bundledConfig().readText())
        assertEquals(
            emptyList(),
            duplicates,
            "Duplicate top-level keys in detekt.yml: $duplicates",
        )
    }

    private fun parsedConfig(): Map<*, *> {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .build()

        val parsed = bundledConfig().openStream().use(Load(settings)::loadFromInputStream)
        return assertIs<Map<*, *>>(parsed)
    }

    private fun bundledConfig(): URL = assertNotNull(
        WriteDetektConfig::class.java.getResource("detekt.yml"),
        "The shared detekt config is missing from the plugins resources.",
    )

    private fun duplicateTopLevelKeys(yaml: String): List<String> =
        yaml.lineSequence()
            .mapNotNull(::topLevelKey)
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .sorted()

    private fun topLevelKey(line: String): String? =
        line.indexOf(':')
            .takeIf { colon ->
                colon > 0 &&
                    !line[0].isWhitespace() &&
                    line[0] != '#' &&
                    line.trimEnd() !in DOCUMENT_MARKERS
            }
            ?.let { colon ->
                line.substring(0, colon).trim().removeSurrounding("'").removeSurrounding("\"")
            }

    private companion object {
        val DOCUMENT_MARKERS = setOf("---", "...")
    }
}
