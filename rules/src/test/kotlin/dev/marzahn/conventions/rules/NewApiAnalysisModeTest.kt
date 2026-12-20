package dev.marzahn.conventions.rules

import android.os.Device
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class NewApiAnalysisModeTest {
    private val workspace = Files.createTempDirectory("new-api").toFile()
    private val database = File(requireNotNull(javaClass.getResource("/api-versions.xml")).toURI())

    private val source = workspace.resolve("Use.kt").apply {
        writeText(
            """
            import android.os.Device

            fun use(d: Device) = d.start()

            """.trimIndent(),
        )
    }

    private val config = workspace.resolve("detekt.yml").apply {
        writeText(
            """
            conventions:
              active: true
              NewApi:
                active: true
                minSdk: 26
                apiDatabase: '${database.path}'
            """.trimIndent(),
        )
    }

    private fun findings(vararg libraries: Class<*>) =
        detektFindings(source, config, *libraries).map { it.ruleInstance.id }

    @Test
    fun `light analysis reports nothing`() {
        assertEquals(emptyList(), findings())
    }

    @Test
    fun `the same input is reported with type resolution`() {
        assertEquals(listOf("NewApi"), findings(Device::class.java))
    }
}
