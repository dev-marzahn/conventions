package dev.marzahn.conventions.gradle

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

@Category(SampleBuilds::class)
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
                ${SampleBuild.pluginRequest("conventions.kmp-library")} apply false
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

    @Test
    fun `a KMP library's typed detekt tasks come from the build cache across different checkout paths`() {
        val cacheDir = dir.newFolder("build-cache")
        val firstDir = dir.newFolder("first")
        val secondDir = dir.newFolder("nested", "second")
        val first = kmpCacheSample(firstDir, cacheDir)
        val second = kmpCacheSample(secondDir, cacheDir)

        val firstRun = first.run("check", "--build-cache")
        assertEquals(TaskOutcome.SUCCESS, firstRun.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, firstRun.task(":detektMainAndroid")?.outcome)

        val secondRun = second.run("check", "--build-cache")
        assertEquals(TaskOutcome.FROM_CACHE, secondRun.task(":detektMainJvm")?.outcome)
        assertEquals(TaskOutcome.FROM_CACHE, secondRun.task(":detektMainAndroid")?.outcome)

        val rootsFilePath = "build/conventions/detekt/kmp-shared-source-roots.yml"
        val firstRoots = first.read(rootsFilePath)
        val secondRoots = second.read(rootsFilePath)
        assertEquals(firstRoots, secondRoots)
        val configuredRoots = Regex("'([^']+)'").findAll(firstRoots).map { it.groupValues[1] }.toList()
        assertTrue(configuredRoots.isNotEmpty(), "Expected shared source roots in:\n$firstRoots")
        assertTrue(
            configuredRoots.none { Path.of(it).isAbsolute },
            "Shared source roots config must hold no absolute paths:\n$firstRoots",
        )
        assertContains(configuredRoots, "src/commonMain/kotlin")
    }

    @Test
    fun `a symlinked shared KMP source root allows kotlinx coroutines IO without affecting platform files`() {
        val realShared = dir.newFolder("real-shared")
        val projectDir = dir.newFolder("project")
        val linkedCommon = projectDir.resolve("src/linkedCommon")
        linkedCommon.parentFile.mkdirs()
        Files.createSymbolicLink(linkedCommon.toPath(), realShared.toPath())

        val sample = kmpSampleWithCoroutines(
            rootDir = projectDir,
            extraKotlinBlock = """
                sourceSets.commonMain {
                    kotlin.srcDir("src/linkedCommon")
                }
            """,
        )
        sample.write("src/linkedCommon/sample/LinkedIo.kt", ioClassSource("LinkedIo"))
        sample.write("src/jvmMain/kotlin/sample/JvmIo.kt", ioClassSource("JvmIo"))

        val result = sample.runAndFail("check", "--continue")

        assertEquals(TaskOutcome.SUCCESS, result.task(":detektMainAndroid")?.outcome)
        assertEquals(TaskOutcome.FAILED, result.task(":detektMainJvm")?.outcome)
        assertContains(result.output, "JvmIo.kt")
        assertContains(result.output, "The import 'kotlinx.coroutines.IO' is unused. [UnusedImport]")
        assertFalse("LinkedIo.kt" in result.output, "Symlinked shared source was reported:\n${result.output}")
        assertContains(sample.read("build/conventions/detekt/kmp-shared-source-roots.yml"), "'src/linkedCommon'")
    }

    @Test
    fun `typed KMP detekt and baseline tasks reject a per-task basePath override`() {
        val sample = kmpSampleWithCoroutines(
            extraBuildScript = """
                val overrideTask = providers.gradleProperty("overrideTask").orNull
                if (overrideTask != null) {
                    tasks.named(overrideTask) {
                        when (this) {
                            is dev.detekt.gradle.Detekt -> basePath.set(file("other").absolutePath)
                            is dev.detekt.gradle.DetektCreateBaselineTask -> basePath.set(file("other").absolutePath)
                        }
                    }
                }
            """,
        )

        val detektFailure = sample.runAndFail("detektMainJvm", "-PoverrideTask=detektMainJvm")
        assertContains(detektFailure.output, "task ':detektMainJvm' property 'basePath' cannot be changed any further")

        val baselineFailure = sample.runAndFail("detektBaselineMainJvm", "-PoverrideTask=detektBaselineMainJvm")
        assertContains(
            baselineFailure.output,
            "task ':detektBaselineMainJvm' property 'basePath' cannot be changed any further",
        )
    }

    private fun kmpCacheSample(projectDir: File, cacheDir: File): SampleBuild {
        val sample = kmpSampleWithCoroutines(rootDir = projectDir)
        projectDir.resolve("settings.gradle.kts").appendText(
            """
            buildCache {
                local {
                    directory = file("${cacheDir.invariantSeparatorsPath}")
                }
            }
            """.trimIndent() + "\n",
        )
        sample.write("src/commonMain/kotlin/sample/IoDispatcher.kt", ioClassSource("IoDispatcher"))
        return sample
    }

    private fun kmpSampleWithCoroutines(
        rootDir: File = dir.root,
        extraBuildScript: String = "",
        extraKotlinBlock: String = "",
    ): SampleBuild {
        val sample = SampleBuild(
            rootDir,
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
                $extraKotlinBlock
            }
            $extraBuildScript
            """,
        )
        sample.writeKotlinClass("src/jvmMain/kotlin", "Desktop")
        sample.writeKotlinClass("src/androidMain/kotlin", "Android")
        return sample
    }
}
