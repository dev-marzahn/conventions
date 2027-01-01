package dev.marzahn.conventions.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

private const val CHANGED_FILES = "build/affected-check/changed-files.txt"

@Category(SampleBuilds::class)
class AffectedCheckPluginTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun compiledClasses(): Set<String> =
        dir.root.walk().filter { it.extension == "class" }.map { it.nameWithoutExtension }.toSet()

    private fun includeEveryKindOfModule(sample: SampleBuild) {
        sample.include(":jvm", ":group:kmp", ":app", ":benchmark")
        sample.write("jvm/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
        sample.write(
            "group/kmp/build.gradle.kts",
            """
            plugins { id("conventions.kmp-library") }

            kotlin {
                android {
                    namespace = "sample.library"
                    withJava()
                    withHostTest {}
                    withDeviceTest {}
                }
            }
            """,
        )
        sample.write(
            "app/build.gradle.kts",
            """
            plugins { id("conventions.android-app") }

            android { namespace = "sample.app" }
            """,
        )
        sample.write("app/src/main/AndroidManifest.xml", "<manifest />")
        sample.write(
            "benchmark/build.gradle.kts",
            """
            plugins { id("com.android.test") }

            android {
                namespace = "sample.benchmark"
                compileSdk = 36
                targetProjectPath = ":app"
            }
            """,
        )
    }

    @Test
    fun `every target of every module compiles, and an unchanged rerun compiles nothing`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        includeEveryKindOfModule(sample)
        val classBySources = mapOf(
            "jvm/src/main" to "JvmMain",
            "jvm/src/test" to "JvmTest",
            "group/kmp/src/jvmMain" to "KmpJvmMain",
            "group/kmp/src/jvmTest" to "KmpJvmTest",
            "group/kmp/src/androidMain" to "KmpAndroidMain",
            "group/kmp/src/androidHostTest" to "KmpAndroidHostTest",
            "group/kmp/src/androidDeviceTest" to "KmpAndroidDeviceTest",
            "app/src/main" to "AppMain",
            "app/src/test" to "AppTest",
            "app/src/androidTest" to "AppDeviceTest",
            "benchmark/src/main" to "Benchmark",
        )
        classBySources.forEach { (sources, name) -> sample.writeKotlinClass("$sources/kotlin", name) }
        sample.write("group/kmp/src/androidMain/java/KmpAndroidJava.java", "class KmpAndroidJava {}")
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()

        val first = sample.run("affectedCheck")

        assertEquals(emptySet(), classBySources.values.toSet() + "KmpAndroidJava" - compiledClasses())
        assertNull(first.task(":app:compileReleaseKotlin"))

        val unchanged = sample.run("affectedCheck")

        assertContains(unchanged.output, "Reusing configuration cache")
        val compiledAgain = unchanged.taskPaths(TaskOutcome.SUCCESS).filter { "compile" in it }
        assertEquals(emptyList(), compiledAgain, unchanged.output)
    }

    @Test
    fun `an edit reuses the configuration cache and reaches the readers of the change set`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.affected-check",
            """
            tasks.register<Copy>("reader") {
                from(tasks.named("changedFiles"))
                into(layout.buildDirectory.dir("reader"))
            }
            """,
        )
        sample.write("Sample.kt", "class Sample")
        SampleRepository(dir.root).commitAsRemoteDefaultBranch()

        sample.run("reader")
        assertEquals("", sample.read(CHANGED_FILES))

        val unchanged = sample.run("reader")
        assertEquals(TaskOutcome.UP_TO_DATE, unchanged.task(":reader")?.outcome)

        sample.write("Sample.kt", "class Edited")
        val edited = sample.run("reader")

        assertContains(edited.output, "Reusing configuration cache")
        assertEquals(TaskOutcome.SUCCESS, edited.task(":reader")?.outcome)
        assertEquals("M\tSample.kt\n", sample.read(CHANGED_FILES))
    }

    @Test
    fun `the build script names the base branch`() {
        val sample = SampleBuild(
            dir.root,
            "conventions.affected-check",
            """affectedCheck { baseBranch = "release" }""",
        )
        SampleRepository(dir.root).commitAsRemoteBranch("release")

        sample.run("affectedCheck")

        assertEquals("", sample.read(CHANGED_FILES))
    }
}
