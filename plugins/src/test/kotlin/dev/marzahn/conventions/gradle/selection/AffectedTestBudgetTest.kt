package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.SampleBuild
import dev.marzahn.conventions.gradle.SampleRepository
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.rules.TemporaryFolder

private const val STORE = "data/src/main/kotlin/Store.kt"
private const val DURATIONS = "test-durations.txt"
private const val NOTHING_LEFT_OUT = "The test budget left no test to the pull request's checks."

class AffectedTestBudgetTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun changedStore(checkout: File, budget: String): SampleBuild =
        SampleBuild(
            checkout,
            "conventions.affected-check",
            "affectedCheck { testBudget = kotlin.time.Duration.$budget }",
        ).apply {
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
            write("app/src/main/kotlin/Screen.kt", "class Screen { fun rows() = Store().rows() }")
            write(
                "data/src/test/kotlin/StoreTest.kt",
                """
                import org.junit.jupiter.api.Nested
                import org.junit.jupiter.api.Test

                class StoreTest {
                    @Test fun storeTest() { Store().rows() }

                    @Nested inner class Empty { @Test fun emptyStoreTest() = Unit }
                }
                """,
            )
            write("data/src/test/kotlin/OtherTest.kt", testClass("OtherTest", ""))
            write("app/src/test/kotlin/ScreenTest.kt", testClass("ScreenTest", "Screen().rows()"))
            write(
                "app/src/test/kotlin/SlowScreenTest.kt",
                testClass("SlowScreenTest", "Screen().rows()", annotation = """@org.junit.jupiter.api.Tag("heavy")"""),
            )
            write("app/src/test/kotlin/FakeScreen.kt", "class FakeScreen { val screen = Screen() }")
            SampleRepository(checkout).commitAsRemoteDefaultBranch()
            write(STORE, "class Store { fun rows() = 2 }")
        }

    private fun changedSlowStore(checkout: File): SampleBuild =
        changedStore(checkout, budget = "parse(\"20s\")").apply { write(DURATIONS, ":data\tStoreTest\t600000") }

    private fun testClass(name: String, body: String, annotation: String = ""): String {
        val method = name.replaceFirstChar(Char::lowercase)
        return "class $name { $annotation @org.junit.jupiter.api.Test fun $method() { $body } }"
    }

    private fun SampleBuild.testsRun(): Set<String> =
        testsRunBy("affectedTest", "data") + testsRunBy("affectedTest", "app")

    private fun SampleBuild.listed(file: String): Map<String, List<String>> =
        listOf("data", "app").associateWith { linesOf("$it/build/affected-check/$file") }

    private fun SampleBuild.linesOf(file: String): List<String> = read(file).lines().filter(String::isNotEmpty)

    @Test
    fun `tests past the budget are named, and a rerun and another checkout leave out the same ones`() {
        val sample = changedSlowStore(dir.newFolder("first"))
        val leftOut = "Test classes the test budget left to the pull request's checks (1):\n  :app: ScreenTest\n"
        val selectedTests = mapOf("data" to listOf("StoreTest"), "app" to listOf("FakeScreen", "SlowScreenTest"))
        val testsLeftOut = mapOf("data" to emptyList(), "app" to listOf("ScreenTest"))

        assertContains(sample.run("affectedCheck").output, leftOut)
        assertEquals(setOf("storeTest", "emptyStoreTest"), sample.testsRun())
        assertEquals(selectedTests, sample.listed("selected-tests.txt"))
        assertEquals(testsLeftOut, sample.listed("tests-left-out.txt"))

        val rerun = sample.run("affectedCheck")

        assertContains(rerun.output, leftOut)
        listOf(":selectAffectedTests", ":data:affectedTest", ":app:affectedTest")
            .forEach { assertEquals(TaskOutcome.UP_TO_DATE, rerun.task(it)?.outcome, it) }

        val otherCheckout = changedSlowStore(dir.newFolder("nested", "second"))
        otherCheckout.run("affectedCheck")

        assertEquals(selectedTests, otherCheckout.listed("selected-tests.txt"))
        assertEquals(testsLeftOut, otherCheckout.listed("tests-left-out.txt"))

        sample.write("gradle.properties", sample.read("gradle.properties") + "sample=1")

        assertContains(sample.run("affectedCheck").output, NOTHING_LEFT_OUT)
        assertEquals(setOf("storeTest", "emptyStoreTest", "otherTest", "screenTest"), sample.testsRun())
    }

    @Test
    fun `a test that no one has recorded yet spends the budget too`() {
        val sample = changedStore(dir.root, budget = "parse(\"1ms\")")

        sample.run("selectAffectedTests")

        assertEquals(mapOf("data" to emptyList(), "app" to listOf("ScreenTest")), sample.listed("tests-left-out.txt"))
        assertContains(sample.listed("selected-tests.txt").getValue("data"), "StoreTest")
    }

    @Test
    fun `an app switches the budget off, and records each fast test class, in one run with the check too`() {
        val sample = changedStore(dir.root, budget = "INFINITE")

        assertContains(sample.run("affectedCheck").output, NOTHING_LEFT_OUT)
        assertEquals(setOf("storeTest", "emptyStoreTest", "screenTest"), sample.testsRun())

        sample.run("recordTestDurations", "affectedCheck")

        assertEquals(
            listOf(":app\tScreenTest", ":data\tOtherTest", ":data\tStoreTest"),
            sample.linesOf(DURATIONS).map { it.substringBeforeLast('\t') },
        )
    }

    @Test
    fun `a broken line of recorded durations fails with the way to fix it`() {
        val sample = changedStore(dir.root, budget = "ZERO")
        sample.write(DURATIONS, "<<<<<<< HEAD")

        val failure = sample.runAndFail("selectAffectedTests")

        assertContains(failure.output, "one is \"<<<<<<< HEAD\"")
        assertContains(failure.output, "./gradlew recordTestDurations")
    }
}
