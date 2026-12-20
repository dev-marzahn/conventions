package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class DetektKmpUnusedImportTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `a KMP library's check allows kotlinx coroutines IO imported in commonMain`() {
        val sample = kmpSampleWithCoroutines()
        sample.write(
            "src/commonMain/kotlin/sample/IoDispatcher.kt",
            """
            package sample

            import kotlinx.coroutines.CoroutineDispatcher
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.IO
            import kotlinx.coroutines.Runnable

            class IoDispatcher(
                val dispatcher: CoroutineDispatcher = Dispatchers.IO,
                val task: Runnable = Runnable {},
            )
            """,
        )

        val result = sample.run("check")

        assertEquals(TaskOutcome.SUCCESS, result.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":detektMainAndroid")?.outcome)
    }

    @Test
    fun `a KMP library's check fails on unused imports in commonMain and jvmMain including shadowed extension names`() {
        val sample = kmpSampleWithCoroutines()
        sample.write(
            "src/commonMain/kotlin/sample/CommonUnused.kt",
            """
            package sample

            import kotlinx.coroutines.CoroutineDispatcher
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.IO
            import kotlinx.coroutines.Job
            import kotlinx.coroutines.cancel

            class CommonUnused(val dispatcher: CoroutineDispatcher = Dispatchers.IO) {
                fun stop(job: Job) = job.cancel()
            }
            """,
        )
        sample.write(
            "src/commonMain/kotlin/sample/CommonUnusedType.kt",
            """
            package sample

            import kotlinx.coroutines.Job

            class CommonUnusedType
            """,
        )
        sample.write(
            "src/jvmMain/kotlin/sample/JvmUnused.kt",
            """
            package sample

            import java.io.File

            class JvmUnused
            """,
        )

        val result = sample.runAndFail("check", "--continue")

        assertEquals(TaskOutcome.FAILED, result.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.FAILED, result.task(":detektMainAndroid")?.outcome)
        assertContains(result.output, "The import 'kotlinx.coroutines.cancel' is unused. [UnusedImport]")
        assertContains(result.output, "The import 'kotlinx.coroutines.Job' is unused. [UnusedImport]")
        assertContains(result.output, "The import 'java.io.File' is unused. [UnusedImport]")
        assertFalse(
            "The import 'kotlinx.coroutines.IO' is unused." in result.output,
            "kotlinx.coroutines.IO should not be reported in commonMain:\n${result.output}",
        )
    }

    @Test
    fun `consumer UnusedImport config disables or excludes checks in commonMain`() {
        val sample = kmpSampleWithCoroutines()
        sample.write(
            "config/detekt/detekt.yml",
            """
            style:
              UnusedImport:
                excludes:
                  - '**/Ignored.kt'
            """,
        )
        sample.write(
            "src/commonMain/kotlin/sample/Ignored.kt",
            """
            package sample

            import kotlinx.coroutines.Job

            class Ignored
            """,
        )
        sample.write(
            "src/commonMain/kotlin/sample/Checked.kt",
            """
            package sample

            import kotlinx.coroutines.Job

            class Checked
            """,
        )

        val excludedResult = sample.runAndFail("check")

        assertContains(excludedResult.output, "Checked.kt")
        assertContains(excludedResult.output, "The import 'kotlinx.coroutines.Job' is unused. [UnusedImport]")
        assertFalse("Ignored.kt" in excludedResult.output, "Excluded file was reported:\n${excludedResult.output}")

        sample.write(
            "config/detekt/detekt.yml",
            """
            style:
              UnusedImport:
                active: false
            """,
        )

        val disabledResult = sample.run("check")

        assertEquals(TaskOutcome.SUCCESS, disabledResult.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, disabledResult.task(":detektMainAndroid")?.outcome)
    }

    @Test
    fun `per-target baselines suppress commonMain UnusedImport findings and omit kotlinx coroutines IO`() {
        val sample = kmpSampleWithCoroutines(
            extraBuildScript = """
                detekt {
                    baseline = file("detekt-baseline.xml")
                }
            """,
        )
        sample.write(
            "src/commonMain/kotlin/sample/Baselined.kt",
            """
            package sample

            import kotlinx.coroutines.CoroutineDispatcher
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.IO
            import kotlinx.coroutines.Job

            class Baselined(val dispatcher: CoroutineDispatcher = Dispatchers.IO)
            """,
        )

        sample.run("detektBaselineMainJvm", "detektBaselineMainAndroid")

        val jvmBaseline = sample.read("detekt-baseline-mainJvm.xml")
        val androidBaseline = sample.read("detekt-baseline-mainAndroid.xml")
        assertContains(jvmBaseline, "UnusedImport:Baselined.kt")
        assertContains(androidBaseline, "UnusedImport:Baselined.kt")
        assertFalse("kotlinx.coroutines.IO" in jvmBaseline)
        assertFalse("kotlinx.coroutines.IO" in androidBaseline)

        val check = sample.run("check")

        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, check.task(":detektMainAndroid")?.outcome)
    }

    @Test
    fun `a shared KMP source root outside the module allows kotlinx coroutines IO without affecting platform files`() {
        val sample = SampleBuild(dir.root, "conventions.kmp-library", "")
        sample.write(
            "build.gradle.kts",
            """
            plugins {
                ${sample.pluginRequest("conventions.kmp-library")} apply false
            }
            """,
        )
        sample.include("lib")
        sample.write(
            "lib/build.gradle.kts",
            """
            plugins {
                id("conventions.kmp-library")
            }

            kotlin {
                android {
                    namespace = "sample.lib"
                }
                sourceSets {
                    commonMain {
                        kotlin.srcDir("../shared/kotlin")
                        dependencies {
                            implementation(conventions.kotlinx.coroutines.core)
                        }
                    }
                }
            }
            """,
        )
        sample.write("shared/kotlin/sample/SharedIo.kt", ioClassSource("SharedIo"))
        sample.write("lib/src/jvmMain/kotlin/sample/JvmIo.kt", ioClassSource("JvmIo"))
        sample.writeKotlinClass("lib/src/androidMain/kotlin", "Android")

        val result = sample.runAndFail(":lib:check", "--continue")

        assertEquals(TaskOutcome.SUCCESS, result.task(":lib:detektMainAndroid")?.outcome)
        assertEquals(TaskOutcome.FAILED, result.task(":lib:detektMainJvm")?.outcome)
        assertContains(result.output, "JvmIo.kt")
        assertContains(result.output, "The import 'kotlinx.coroutines.IO' is unused. [UnusedImport]")
        assertFalse("SharedIo.kt" in result.output, "External shared source was reported:\n${result.output}")
    }

    private fun ioClassSource(className: String): String =
        """
        package sample

        import kotlinx.coroutines.CoroutineDispatcher
        import kotlinx.coroutines.Dispatchers
        import kotlinx.coroutines.IO

        class $className(val dispatcher: CoroutineDispatcher = Dispatchers.IO)
        """

    @Test
    fun `a JVM-only module's check still fails on an unused import`() {
        val sample = SampleBuild(dir.root, "conventions.kotlin-jvm", "")
        sample.write(
            "src/main/kotlin/sample/Unused.kt",
            """
            package sample

            import java.io.File

            class Unused
            """,
        )

        val result = sample.runAndFail("check")

        assertEquals(TaskOutcome.FAILED, result.task(":detektMain")?.outcome)
        assertContains(result.output, "The import 'java.io.File' is unused. [UnusedImport]")
    }

    private fun kmpSampleWithCoroutines(extraBuildScript: String = ""): SampleBuild {
        val sample = SampleBuild(
            dir.root,
            "conventions.kmp-library",
            """
            kotlin {
                android {
                    namespace = "sample.library"
                }
                sourceSets {
                    commonMain.dependencies {
                        implementation(conventions.kotlinx.coroutines.core)
                    }
                }
            }
            $extraBuildScript
            """,
        )
        sample.writeKotlinClass("src/jvmMain/kotlin", "Desktop")
        sample.writeKotlinClass("src/androidMain/kotlin", "Android")
        return sample
    }
}
