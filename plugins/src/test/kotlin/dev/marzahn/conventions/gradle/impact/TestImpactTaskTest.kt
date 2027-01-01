package dev.marzahn.conventions.gradle.impact

import dev.marzahn.conventions.gradle.SampleBuild
import dev.marzahn.conventions.gradle.SampleBuilds
import dev.marzahn.conventions.testing.impact.TestImpact
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class TestImpactTaskTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `the task is up to date when no class changed, and another checkout takes it from the build cache`() {
        val checkout = dir.newFolder("first")
        val sample = twoModuleSample(checkout, SCREEN)

        assertEquals(TaskOutcome.SUCCESS, sample.runTestImpact().outcome())
        assertEquals(TaskOutcome.UP_TO_DATE, sample.runTestImpact().outcome())

        sample.write(SCREEN_FILE, SCREEN.replace(" = ", "  =  "))
        assertEquals(TaskOutcome.UP_TO_DATE, sample.runTestImpact().outcome())

        val otherCheckout = dir.newFolder("nested", "second")
        assertEquals(TaskOutcome.FROM_CACHE, twoModuleSample(otherCheckout, SCREEN).runTestImpact().outcome())
        assertEquals(setOf("SampleTest.kt", "Screen.kt", "Limit.kt"), reachIn(checkout))
        assertEquals(reachIn(checkout), reachIn(otherCheckout))
    }

    @Test
    fun `an edit that newly names a const is seen while the configuration cache is reused`() {
        val checkout = dir.newFolder("checkout")
        val sample = twoModuleSample(checkout, SCREEN.replace("LIMIT * 2", "42"))
        sample.runTestImpact()
        assertEquals(setOf("SampleTest.kt", "Screen.kt"), reachIn(checkout))

        sample.write(SCREEN_FILE, SCREEN)
        val result = sample.runTestImpact()

        assertContains(result.output, "Reusing configuration cache.")
        assertEquals(TaskOutcome.SUCCESS, result.outcome())
        assertEquals(setOf("SampleTest.kt", "Screen.kt", "Limit.kt"), reachIn(checkout))
    }

    private fun SampleBuild.runTestImpact(): BuildResult = run("testImpact", "--build-cache")

    private fun BuildResult.outcome(): TaskOutcome? = task(":testImpact")?.outcome

    private fun reachIn(checkout: File): Set<String> =
        TestImpact.read(checkout.resolve("build/affected-check/test-impact.txt")).testClasses.single().sourceFiles

    private fun twoModuleSample(checkout: File, screen: String): SampleBuild =
        SampleBuild(checkout, "conventions.kotlin-jvm", BUILD_SCRIPT).apply {
            include("data")
            checkout.resolve("settings.gradle.kts").appendText(
                """buildCache { local { directory = file("${dir.root.resolve("cache").invariantSeparatorsPath}") } }""",
            )
            write("data/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
            write("data/src/main/kotlin/Limit.kt", "const val LIMIT = 21")
            write(SCREEN_FILE, screen)
            write(
                "src/test/kotlin/SampleTest.kt",
                "class SampleTest { @org.junit.jupiter.api.Test fun runs() { Screen().rows() } }",
            )
        }

    private companion object {
        const val SCREEN_FILE = "src/main/kotlin/Screen.kt"
        const val SCREEN = "class Screen { fun rows() = LIMIT * 2 }"
        const val BUILD_SCRIPT = """
            apply(plugin = "conventions.affected-check")

            dependencies {
                implementation(project(":data"))
            }
            """
    }
}
