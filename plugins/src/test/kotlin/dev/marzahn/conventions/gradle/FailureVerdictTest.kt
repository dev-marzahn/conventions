package dev.marzahn.conventions.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder

private const val STORE = "data/src/main/kotlin/sample/Store.kt"

class FailureVerdictTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val repository by lazy { SampleRepository(dir.root) }
    private val fastCheck = arrayOf("fastCheck", "--continue", "--build-cache")
    private val judgedFastCheck = arrayOf(*fastCheck, "-Pconventions.failureVerdict=true")

    private fun SampleBuild.verdict(): String = read("build/flaky-tests/verdict.json")

    private fun BuildResult.outcomes(vararg tasks: String): Map<String, TaskOutcome?> =
        tasks.associateWith { task(it)?.outcome }

    private fun SampleBuild.writeStore(rows: Int) = write(
        STORE,
        """
        package sample

        class Store {
            val rows: Int = $rows
        }
        """,
    )

    private fun SampleBuild.writeTest(module: String, name: String, body: String) = write(
        "$module/src/test/kotlin/sample/$name.kt",
        """
        package sample

        import kotlin.test.Test

        class $name {
            @Test
            fun works() {
                $body
            }
        }
        """,
    )

    private fun twoModules(): SampleBuild =
        SampleBuild(dir.root, "conventions.affected-check", "").apply {
            include(":data", ":app")
            write("data/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
            write(
                "app/build.gradle.kts",
                """
                plugins { id("conventions.kotlin-jvm") }

                dependencies { implementation(project(":data")) }
                """,
            )
            writeStore(rows = 1)
            writeTest("data", "StoreTest", """check(Store().rows == 1) { "lost rows" }""")
        }

    @Test
    fun `each failed test says whether the change reaches it, and fails again in every later run`() {
        val sample = twoModules()
        sample.write(
            "data/src/test/kotlin/sample/ClockTest.kt",
            """
            package sample

            import kotlin.test.Test
            import org.junit.jupiter.api.Nested

            class ClockTest {
                @Nested
                inner class AtMidnight {
                    @Test
                    fun ticks() {
                        error("late")
                    }
                }
            }
            """,
        )
        sample.writeTest("data", "SharedNameTest", """error("in data")""")
        sample.writeTest("app", "SharedNameTest", "check(Store().rows > 0)")
        sample.writeTest("app", "PagerTest", """error("no page")""")
        repository.commitAsRemoteDefaultBranch()
        sample.writeStore(rows = 2)
        sample.write("app/src/main/resources/pages.txt", "3")
        val verdict = """{"failures":[""" +
            """{"test":"sample.ClockTest","reachable":false,"message":"ticks: late"},""" +
            """{"test":"sample.PagerTest","reachable":true,"message":"works: no page"},""" +
            """{"test":"sample.SharedNameTest","reachable":true,"message":"works: in data"},""" +
            """{"test":"sample.StoreTest","reachable":true,"message":"works: lost rows"}]}"""

        sample.run(*judgedFastCheck)

        assertEquals(verdict, sample.verdict())

        val rerun = sample.run(*judgedFastCheck)

        assertContains(rerun.output, "Reusing configuration cache")
        assertEquals(verdict, sample.verdict())

        listOf("data/build", "app/build").forEach { File(dir.root, it).deleteRecursively() }
        val fromCleanModules = sample.run(*judgedFastCheck)

        assertEquals(TaskOutcome.FROM_CACHE, fromCleanModules.task(":data:compileKotlin")?.outcome)
        assertEquals(verdict, sample.verdict())

        val plain = sample.runAndFail(*fastCheck)

        assertEquals(
            mapOf(":data:fastTest" to TaskOutcome.FAILED, ":app:fastTest" to TaskOutcome.FAILED),
            plain.outcomes(":data:fastTest", ":app:fastTest"),
        )
    }

    @Test
    fun `an app that builds into another directory still has its verdict where the check looks for it`() {
        val sample = twoModules()
        val rootBuild = sample.read("build.gradle.kts")
        sample.write("build.gradle.kts", rootBuild + """layout.buildDirectory = file("out")""")
        repository.commitAsRemoteDefaultBranch()
        sample.writeStore(rows = 2)

        sample.run(*judgedFastCheck)

        assertEquals(
            """{"failures":[{"test":"sample.StoreTest","reachable":true,"message":"works: lost rows"}]}""",
            sample.verdict(),
        )
    }

    @Test
    fun `a failed test that the time budget left out is still one the change reaches`() {
        val sample = twoModules()
        val rootBuild = sample.read("build.gradle.kts")
        sample.write("build.gradle.kts", rootBuild + "affectedCheck { testBudget = kotlin.time.Duration.ZERO }")
        sample.writeTest("app", "PagerTest", """check(Store().rows == 1) { "no page" }""")
        repository.commitAsRemoteDefaultBranch()
        sample.writeStore(rows = 2)

        sample.run("selectAffectedTests", *judgedFastCheck)

        assertEquals("sample.PagerTest\n", sample.read("app/build/affected-check/tests-left-out.txt"))
        assertEquals(
            """{"failures":[""" +
                """{"test":"sample.PagerTest","reachable":true,"message":"works: no page"},""" +
                """{"test":"sample.StoreTest","reachable":true,"message":"works: lost rows"}]}""",
            sample.verdict(),
        )
    }

    @Test
    fun `a changed device test and copy-paste baseline reach no failed test`() {
        val sample = SampleBuild(dir.root, "conventions.affected-check", "")
        sample.include(":app")
        sample.write(
            "app/build.gradle.kts",
            """
            plugins { id("conventions.android-app") }

            android { namespace = "sample.app" }
            """,
        )
        sample.write("app/src/main/AndroidManifest.xml", "<manifest />")
        sample.writeTest("app", "WakeTest", """error("late")""")
        repository.commitAsRemoteDefaultBranch()
        sample.writeKotlinClass("app/src/androidTest/kotlin", "WakeDeviceTest")
        sample.write("app/config/cpd/baseline.txt", "")

        sample.run(*judgedFastCheck)

        assertEquals(
            """{"failures":[{"test":"sample.WakeTest","reachable":false,"message":"works: late"}]}""",
            sample.verdict(),
        )
    }

    @Test
    fun `a failed test fails the build when nothing tells what the change reaches, and an empty change reaches all`() {
        val sample = twoModules()
        repository.commit()

        sample.run(*judgedFastCheck)

        assertEquals("""{"failures":[]}""", sample.verdict())

        sample.writeStore(rows = 2)
        val withoutMergeBase = sample.runAndFail(*judgedFastCheck)

        assertContains(withoutMergeBase.output, "These fast tests failed: sample.StoreTest.")
        assertContains(withoutMergeBase.output, "have no merge base here")

        sample.writeTest("app", "StoreTest", "check(Store().rows > 0)")
        repository.commitAsRemoteDefaultBranch()
        val withoutImpact = sample.runAndFail(*judgedFastCheck, "--exclude-task", ":data:testImpact")

        assertContains(withoutImpact.output, "No testImpact result covers sample.StoreTest in :data")

        val dataBuild = sample.read("data/build.gradle.kts")
        sample.write("data/build.gradle.kts", dataBuild + """tasks.named("testImpact") { enabled = false }""")
        val withDisabledImpact = sample.runAndFail(*judgedFastCheck)

        assertContains(withDisabledImpact.output, "No testImpact result covers sample.StoreTest in :data")

        File(dir.root, "data/build").deleteRecursively()
        sample.write("data/build.gradle.kts", dataBuild + """tasks.named("testImpact") { onlyIf { false } }""")
        val withSkippedImpact = sample.runAndFail(*judgedFastCheck)

        assertContains(withSkippedImpact.output, "No testImpact result covers sample.StoreTest in :data")

        sample.write("data/build.gradle.kts", dataBuild)
        repository.delete("app/src/test/kotlin/sample/StoreTest.kt")
        sample.writeTest("app", "ExportTest", """java.io.File("exported.txt").writeText("rows")""")
        repository.commitAsRemoteDefaultBranch()
        sample.run(*judgedFastCheck)

        assertEquals("rows", sample.read("app/exported.txt"))
        assertEquals(
            """{"failures":[{"test":"sample.StoreTest","reachable":true,"message":"works: lost rows"}]}""",
            sample.verdict(),
        )
    }

    @Test
    fun `a crashed or timed-out test process, a compile error and a detekt finding still fail the build`() {
        val sample = twoModules()
        sample.include(":late", ":broken")
        sample.write(
            "late/build.gradle.kts",
            """
            import java.time.Duration

            plugins { id("conventions.kotlin-jvm") }

            tasks.named("fastTest") { timeout = Duration.ofMillis(1) }
            """,
        )
        sample.writeTest("late", "LateTest", "check(true)")
        sample.write("broken/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
        sample.write("broken/src/main/kotlin/sample/Broken.kt", "val broken: Int = null")
        sample.writeTest("data", "CrashingTest", "Runtime.getRuntime().halt(1)")
        sample.write("app/src/main/kotlin/sample/Empty.kt", "fun empty() {}")
        repository.commitAsRemoteDefaultBranch()

        val failingTasks = arrayOf(":data:fastTest", ":late:fastTest", ":broken:compileKotlin", ":app:detektMain")
        val result = sample.runAndFail(*judgedFastCheck)

        assertEquals(failingTasks.associateWith { TaskOutcome.FAILED }, result.outcomes(*failingTasks))
    }
}
