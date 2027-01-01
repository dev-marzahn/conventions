package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
class FastTestLimitTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `a test over the app's limit fails fastTest and affectedTest on a developer's machine only`() {
        val sample = moduleWithLimitOfZero()
        val limitedTasks = arrayOf("fastTest", "affectedTest")

        val local = sample.runAndFail(*limitedTasks, "--continue", environment = DEVELOPER_MACHINE)

        limitedTasks.forEach { testTask ->
            assertEquals(TaskOutcome.FAILED, local.task(":$testTask")?.outcome, testTask)
            assertEquals(setOf("overLimit", "raised"), sample.testsRunBy(testTask), testTask)
        }
        assertContains(local.output, "2 tests completed, 1 failed")
        assertContains(local.output, OVER_LIMIT_MESSAGE)

        val fromConfigurationCache = sample.runAndFail(*limitedTasks, "--continue", environment = DEVELOPER_MACHINE)

        assertContains(fromConfigurationCache.output, "Reusing configuration cache")
        assertContains(fromConfigurationCache.output, OVER_LIMIT_MESSAGE)

        sample.run("test", "heavyTest", "romTest", environment = DEVELOPER_MACHINE)

        assertEquals(setOf("heavy"), sample.testsRunBy("heavyTest"))
        assertEquals(setOf("rom"), sample.testsRunBy("romTest"))

        sample.run(*limitedTasks, "romTest", environment = CI)
    }

    @Test
    fun `the limit applies beside the JUnit extension an app detects by itself`() {
        val sample = moduleDetectingItsOwnExtension()

        val local = sample.runAndFail("fastTest", environment = DEVELOPER_MACHINE)

        assertContains(local.output, "2 tests completed, 1 failed")
        assertContains(local.output, OVER_LIMIT_MESSAGE)
    }

    private fun moduleDetectingItsOwnExtension(): SampleBuild {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "testTiers { fastTestLimitSeconds = 0 }")
        sample.write(
            "src/test/resources/junit-platform.properties",
            """
            junit.jupiter.extensions.autodetection.enabled=true
            junit.jupiter.extensions.autodetection.include=sample.*
            """,
        )
        sample.write(
            "src/test/resources/META-INF/services/org.junit.jupiter.api.extension.Extension",
            "sample.AppExtension",
        )
        sample.write(
            "src/test/kotlin/sample/TimedTest.kt",
            """
            package sample

            import dev.marzahn.conventions.testing.TimeLimit
            import kotlin.test.Test
            import org.junit.jupiter.api.extension.ExtensionContext
            import org.junit.jupiter.api.extension.ParameterContext
            import org.junit.jupiter.api.extension.ParameterResolver

            class AppExtension : ParameterResolver {
                override fun supportsParameter(parameter: ParameterContext, test: ExtensionContext) = true

                override fun resolveParameter(parameter: ParameterContext, test: ExtensionContext) = "resolved"
            }

            class TimedTest {
                @Test
                fun overLimit() = Unit

                @TimeLimit(seconds = 60)
                @Test
                fun needsTheAppExtension(resolved: String) = check(resolved == "resolved")
            }
            """,
        )
        return sample
    }

    private fun moduleWithLimitOfZero(): SampleBuild {
        val sample = SampleBuild(
            dir.root,
            "conventions.kotlin-jvm",
            """
            apply(plugin = "conventions.affected-check")

            tasks.register<Test>("romTest") {
                testClassesDirs = sourceSets.test.get().output.classesDirs
                classpath = sourceSets.test.get().runtimeClasspath
                useJUnitPlatform { includeTags("rom") }
            }

            testTiers {
                ownTags.add("rom")
                fastTestLimitSeconds = 0
            }
            """,
        )
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()
        sample.write(
            "src/test/kotlin/sample/TimedTest.kt",
            """
            package sample

            import dev.marzahn.conventions.testing.TimeLimit
            import kotlin.test.Test
            import org.junit.jupiter.api.Tag

            class TimedTest {
                @Test
                fun overLimit() = Unit

                @TimeLimit(seconds = 60)
                @Test
                fun raised() = Unit

                @Tag("heavy")
                @Test
                fun heavy() = Unit

                @Tag("rom")
                @Test
                fun rom() = Unit
            }
            """,
        )
        return sample
    }

    private companion object {
        const val OVER_LIMIT_MESSAGE = "sample.TimedTest > overLimit(): Took "
        val DEVELOPER_MACHINE = mapOf("CI" to null)
        val CI = mapOf("CI" to "true")
    }
}
