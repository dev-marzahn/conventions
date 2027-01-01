package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.SampleBuild
import dev.marzahn.conventions.gradle.SampleBuilds
import dev.marzahn.conventions.gradle.SampleRepository
import dev.marzahn.conventions.testing.selection.ModuleTestClass
import dev.marzahn.conventions.testing.selection.TestClassTime
import dev.marzahn.conventions.testing.selection.TestRun
import dev.marzahn.conventions.testing.selection.TestRunHistory
import dev.marzahn.conventions.testing.selection.TimeSpan
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.experimental.categories.Category
import org.junit.rules.TemporaryFolder

private const val STORE = "data/src/main/kotlin/Store.kt"
private const val FIRST_START = 1_798_000_000_000

@Category(SampleBuilds::class)
class ReportTestTimeTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val checkout by lazy { dir.root.resolve("checkout") }
    private val repository by lazy { SampleRepository(checkout) }
    private val historyDirectory by lazy { checkout.resolve(".git/affected-check/test-runs/tv") }
    private val history by lazy { TestRunHistory(historyDirectory) }

    private fun buildInSubfolderOf(checkout: File): SampleBuild =
        SampleBuild(checkout.resolve("tv"), "conventions.affected-check", "").apply {
            include(":data", ":app")
            write("config/detekt/detekt.yml", "style:\n  FunctionOnlyReturningConstant:\n    active: false")
            write("data/build.gradle.kts", """plugins { id("conventions.kotlin-jvm") }""")
            write(
                "app/build.gradle.kts",
                """
                plugins { id("conventions.kotlin-jvm") }

                dependencies { implementation(project(":data")) }
                """,
            )
            write(STORE, "class Store { fun rows() = 1 }")
            write(
                "data/src/test/kotlin/StoreTest.kt",
                """
                import org.junit.jupiter.api.*

                class StoreTest {
                    @Test fun storeTest() { Store().rows() }

                    @Nested inner class Empty { @Test fun emptyStoreTest() = Unit }
                }
                """,
            )
            write(
                "data/src/test/kotlin/OtherTest.kt",
                "class OtherTest { @org.junit.jupiter.api.Test fun otherTest() = Unit }",
            )
            write(
                "app/src/test/kotlin/ScreenTest.kt",
                "class ScreenTest { @org.junit.jupiter.api.Test fun screenTest() { Store().rows() } }",
            )
        }

    private fun runTaking(seconds: Int) = TestRun(
        TimeSpan(startMillis = FIRST_START, endMillis = FIRST_START + seconds * 1_000L),
        listOf(TestClassTime(ModuleTestClass(":data", "StoreTest"), 13.3.seconds)),
    )

    private fun SampleBuild.testClassesSelected(): List<String> =
        listOf("data", "app").map { read("$it/build/affected-check/selected-tests.txt") }

    @Test
    fun `each run that ran tests counts once, in every worktree of the repository`() {
        val sample = buildInSubfolderOf(checkout)
        repository.commitAsRemoteDefaultBranch()
        sample.write(STORE, "class Store { fun rows() = 2 }")

        val first = sample.run("affectedCheck")

        assertContains(first.output, "Test time: no p90 yet. It needs 10 runs and has 1.")
        assertEquals(
            setOf(ModuleTestClass(":data", "StoreTest"), ModuleTestClass(":app", "ScreenTest")),
            history.latest().single().slowestClasses.mapTo(mutableSetOf()) { it.testClass },
        )

        val unchanged = sample.run("affectedCheck")

        assertContains(unchanged.output, "Reusing configuration cache")
        assertContains(unchanged.output, "It needs 10 runs and has 1.")
        listOf(":selectAffectedTests", ":data:affectedTest", ":app:affectedTest")
            .forEach { assertEquals(TaskOutcome.UP_TO_DATE, unchanged.task(it)?.outcome, it) }

        val worktree = dir.root.resolve("worktree")
        repository.git("worktree", "add", "--quiet", "--detach", worktree.path)
        val otherCheckout = buildInSubfolderOf(worktree)
        otherCheckout.write(STORE, "class Store { fun rows() = 2 }")

        assertContains(otherCheckout.run("affectedCheck").output, "It needs 10 runs and has 2.")
        assertEquals(listOf("StoreTest\n", "ScreenTest\n"), sample.testClassesSelected())
        assertEquals(sample.testClassesSelected(), otherCheckout.testClassesSelected())
    }

    @Test
    fun `a failing run counts, a module's affectedTest alone doesn't, and a p90 over the limit fails nothing`() {
        val sample = buildInSubfolderOf(checkout)
        repository.commitAsRemoteDefaultBranch()
        sample.write(STORE, "class Store { fun rows(): Int = error(\"lost\") }")

        assertContains(sample.runAndFail("affectedCheck").output, "It needs 10 runs and has 1.")

        sample.write(STORE, "class Store { fun rows() = 2 }")
        sample.run(":data:affectedTest")

        assertEquals(1, history.latest().size)

        repeat(10) { history.add(runTaking(seconds = 12)) }

        assertContains(
            sample.run("affectedCheck").output,
            "Test time: p90 12.0s over the last 12 runs, within the limit of 20s.\n",
        )

        repeat(20) { history.add(runTaking(seconds = 25)) }

        assertContains(
            sample.run("affectedCheck").output,
            "Test time: p90 25.0s over the last 32 runs, over the limit of 20s. " +
                "The slowest test classes of the run at the p90:\n  :data: StoreTest 13.3s\n",
        )
    }

    @Test
    fun `a time that can't be kept fails nothing`() {
        val sample = buildInSubfolderOf(checkout)
        repository.commitAsRemoteDefaultBranch()
        sample.write(STORE, "class Store { fun rows() = 2 }")
        historyDirectory.parentFile.mkdirs()
        historyDirectory.writeText("a file where the directory belongs")

        val output = sample.run("affectedCheck").output

        assertContains(output, "The test time of this run is not kept: ")
        assertContains(output, "It needs 10 runs and has 0.")
    }
}
