package dev.marzahn.conventions.gradle.impact

import dev.marzahn.conventions.gradle.SampleBuild
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder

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
        assertEquals(mapOf("SampleTest.kt" to 0, "Screen.kt" to 1, "Limit.kt" to 2), reachIn(checkout))
        assertEquals(reachIn(checkout), reachIn(otherCheckout))
    }

    @Test
    fun `an edit that newly names a const is seen while the configuration cache is reused`() {
        val checkout = dir.newFolder("checkout")
        val sample = twoModuleSample(checkout, SCREEN.replace("LIMIT * 2", "42"))
        sample.runTestImpact()
        assertEquals(mapOf("SampleTest.kt" to 0, "Screen.kt" to 1), reachIn(checkout))

        sample.write(SCREEN_FILE, SCREEN)
        val result = sample.runTestImpact()

        assertContains(result.output, "Reusing configuration cache.")
        assertEquals(TaskOutcome.SUCCESS, result.outcome())
        assertEquals(mapOf("SampleTest.kt" to 0, "Screen.kt" to 1, "Limit.kt" to 2), reachIn(checkout))
    }

    private fun SampleBuild.runTestImpact(): BuildResult = run("testImpact", "--build-cache")

    private fun BuildResult.outcome(): TaskOutcome? = task(":testImpact")?.outcome

    private fun reachIn(checkout: File): Map<String, Int> =
        TestImpact.read(checkout.resolve("build/impact.txt")).tests.single().distanceBySourceFile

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
            apply(plugin = "conventions.test-tiers")

            dependencies {
                implementation(project(":data"))
            }

            val dependencyClasses = configurations.testRuntimeClasspath.get().incoming.artifactView {
                componentFilter { it is ProjectComponentIdentifier }
            }.artifacts

            tasks.register<dev.marzahn.conventions.gradle.impact.TestImpactTask>("testImpact") {
                val objects = project.objects
                fun moduleClasses(path: String, classes: Any) =
                    objects.newInstance<dev.marzahn.conventions.gradle.impact.ModuleClasses>().apply {
                        projectPath = path
                        this.classes.from(classes)
                    }
                testClasses.projectPath = project.path
                testClasses.classes.from(sourceSets.test.map { it.output.classesDirs })
                mainClassesInClassPathOrder.add(moduleClasses(project.path, sourceSets.main.map { it.output.classesDirs }))
                mainClassesInClassPathOrder.addAll(
                    dependencyClasses.resolvedArtifacts.map { artifacts ->
                        artifacts.map { artifact ->
                            moduleClasses((artifact.id.componentIdentifier as ProjectComponentIdentifier).projectPath, artifact.file)
                        }
                    },
                )
                sourcesOfAllModules.from("src", "data/src")
                impactFile = layout.buildDirectory.file("impact.txt")
            }
            """
    }
}
