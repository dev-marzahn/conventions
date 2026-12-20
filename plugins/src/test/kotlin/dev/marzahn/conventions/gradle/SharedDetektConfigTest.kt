package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class SharedDetektConfigTest {
    @Test
    fun `the shared detekt config is valid YAML with no duplicate keys`() {
        val resource = assertNotNull(
            javaClass.getResource("detekt.yml"),
            "The shared detekt config is missing from the plugins resources.",
        )
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .build()

        val parsed = resource.openStream().use(Load(settings)::loadFromInputStream)

        val entries = assertIs<Map<*, *>>(parsed)
        assertTrue(entries.isNotEmpty(), "The shared detekt config must not be empty.")
    }
}
