package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertEquals

class SharedDetektConfigTest {
    @Test
    fun `the shared detekt config has no duplicate top-level keys`() {
        val resource = requireNotNull(WriteDetektConfig::class.java.getResource("detekt.yml")) {
            "The shared detekt config is missing from the plugins resources."
        }
        val duplicates = duplicateTopLevelKeys(resource.readText())
        assertEquals(
            emptyList(),
            duplicates,
            "Duplicate top-level keys in detekt.yml: $duplicates",
        )
    }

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
