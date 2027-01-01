package dev.marzahn.conventions.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TestSourceMarkerTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `a listed test folder holds tests and a listed app folder keeps its package named test`() =
        assertToldApart(
            mainSourceRoots = listOf("lib/src"),
            testSourceRoots = listOf("lib/test@jvm"),
            appFiles = listOf("lib/src/Client.kt", "lib/src/test/Fixture.kt"),
            testFiles = listOf("lib/test@jvm/ClientChecks.kt"),
        )

    @Test
    fun `the innermost listed folder decides`() =
        assertToldApart(
            mainSourceRoots = listOf("lib/src", "checks/inner/src"),
            testSourceRoots = listOf("lib/src/verify/kotlin", "checks"),
            appFiles = listOf("checks/inner/src/Server.kt", "lib/src/Client.kt"),
            testFiles = listOf("checks/ServerChecks.kt", "lib/src/verify/kotlin/ClientChecks.kt"),
        )

    @Test
    fun `a listed app folder holds app code even if its name is a test's`() =
        assertToldApart(
            mainSourceRoots = listOf("lib/src/loadTest/kotlin"),
            testSourceRoots = emptyList(),
            appFiles = listOf("lib/src/loadTest/kotlin/Load.kt"),
            testFiles = emptyList(),
        )

    @Test
    fun `a file outside every listed folder is judged by its folder name`() =
        assertToldApart(
            mainSourceRoots = listOf("lib/src"),
            testSourceRoots = listOf("lib/test"),
            appFiles = listOf("other/src/main/kotlin/Server.kt"),
            testFiles = listOf("other/src/jvmTest/kotlin/ServerChecks.kt"),
        )

    private fun assertToldApart(
        mainSourceRoots: List<String>,
        testSourceRoots: List<String>,
        appFiles: List<String>,
        testFiles: List<String>,
    ) {
        (appFiles + testFiles).forEach(::writeProbe)
        val overrides = project.newFile("source-roots.yml").apply {
            writeText(
                """
                conventions:
                  mainSourceRoots: $mainSourceRoots
                  testSourceRoots: $testSourceRoots
                """.trimIndent(),
            )
        }

        val findings = project.findingsByRule(
            setOf(APP_RULE, TEST_RULE),
            CoroutineScope::class.java,
            overrides = overrides,
        )

        assertEquals(appFiles.map(::probe), findings[APP_RULE].orEmpty())
        assertEquals(testFiles.map(::probe), findings[TEST_RULE].orEmpty())
    }

    private fun writeProbe(path: String) {
        val file = project.root.resolve(path)
        file.parentFile.mkdirs()
        file.writeText(
            """
            import kotlin.time.Duration.Companion.seconds
            import kotlin.time.measureTime
            import kotlinx.coroutines.runBlocking

            """.trimIndent() + probe(path),
        )
    }

    private fun probe(path: String): String =
        "fun `in ${path.replace('/', ' ').removeSuffix(".kt")}`() = " +
            "runBlocking { check(measureTime { } < 5.seconds) }"

    private companion object {
        const val APP_RULE = "RunBlockingOutsideMain"
        const val TEST_RULE = "MeasuredTimeAssertion"
    }
}
