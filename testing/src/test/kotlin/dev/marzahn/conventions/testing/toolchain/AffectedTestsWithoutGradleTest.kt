package dev.marzahn.conventions.testing.toolchain

import dev.marzahn.conventions.testing.selection.ChangeReachesTest
import dev.marzahn.conventions.testing.selection.FailedTestClass
import dev.marzahn.conventions.testing.selection.ModuleTestClass
import dev.marzahn.conventions.testing.selection.TestResults
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import org.junit.BeforeClass
import org.junit.ClassRule
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class AffectedTestsWithoutGradleTest {
    @get:Rule
    val resultsRule = TemporaryFolder()

    private val resultsDirectory by lazy { resultsRule.root.resolve("not/yet/there") }
    private val recorded by lazy { mapOf("CONVENTIONS_TEST_RESULTS" to resultsDirectory.path) }

    private fun testsInApp(vararg changedPaths: String): Set<String> = testsIn("app", *changedPaths)

    private fun testsIn(module: String, vararg changedPaths: String): Set<String> =
        sample.runTests(module, sample.affectedBy(*changedPaths)).testsRun.mapTo(mutableSetOf()) {
            it.substringBefore('.')
        }

    private fun failureOf(name: String, reached: ChangeReachesTest, message: String) =
        FailedTestClass(ModuleTestClass("app", name), reached, message)

    @Test
    fun `a changed source runs the fast tests that reach it, in its module and in those that depend on it`() {
        assertEquals(setOf("ScreenTest"), testsInApp("data/src/Store.kt"))
        assertEquals(setOf("StoreTest"), testsIn("data", "data/src/Store.kt"))
        assertEquals(setOf("ScreenTest"), testsInApp("data/src/Limit.kt"))
        assertEquals(setOf("WindowTest"), testsInApp("app/src@jvm/Window.kt"))
        assertEquals(emptySet(), testsInApp("data/src/Unused.kt"))
        assertEquals(emptySet(), testsInApp())
    }

    @Test
    fun `a changed test class runs, and no test of a module that depends on its module`() {
        assertEquals(setOf("WindowTest"), testsInApp("app/test/WindowTest.kt"))
        assertEquals(emptySet(), testsInApp("data/test/StoreTest.kt"))
    }

    @Test
    fun `a file that leaves no class runs every fast test that reaches its module, unless it is a baseline`() {
        assertEquals(setOf("ScreenTest"), testsInApp("data/src/Deleted.kt"))
        assertEquals(setOf("ScreenTest"), testsInApp("data/resources/rows.json"))
        assertEquals(everyFastTestOfApp, testsInApp("app/testResources/rows.json"))
        assertEquals(emptySet(), testsInApp("data/config/cpd/baseline.txt", "README.md"))
    }

    @Test
    fun `a file that configures the build runs every fast test`() {
        listOf(
            "project.yaml",
            "data/module.yaml",
            "templates/jvm.module-template.yaml",
            "libs.versions.toml",
            "gradle/libs.versions.toml",
            "checks/src/Check.kt",
        ).forEach { path -> assertEquals(everyFastTestOfApp, testsInApp(path), path) }
    }

    @Test
    fun `a folder with a module file that the project doesn't list belongs to the module around it`() {
        listOf("app/testResources/fixture/input.json", "app/testResources/sample/app/input.json").forEach { path ->
            assertEquals(everyFastTestOfApp, testsInApp(path), path)
            assertEquals(emptySet(), testsIn("data", path), path)
        }
    }

    @Test
    fun `a module that the project above it doesn't list is a project of its own`() {
        assertEquals(setOf("UnlistedTest"), testsIn("unlisted", "src/Unlisted.kt"))
    }

    @Test
    fun `an Android app's unit tests are selected the same way`() {
        val run = sample.runAndroidTests("app", sample.affectedBy("data/src/Store.kt"))

        assertEquals(setOf("ScreenTest.failsOnTheStore"), run.testsRun)
    }

    @Test
    fun `affected tests without a list of changed files fail the run`() {
        val run = sample.runTests("app", mapOf("CONVENTIONS_TESTS" to "affected"))

        assertNotEquals(0, run.exitCode)
        assertContains(run.output, "CONVENTIONS_CHANGED_FILES names no file")
    }

    @Test
    fun `a run leaves the time of each test class, and for each failed one its message and whether it is in reach`() {
        sample.runTests("data", recorded + sample.changedFiles("data/src/Store.kt"))
        val appRun = sample.runTests("app", recorded + sample.changedFiles("data/src/Store.kt"))

        val results = TestResults.readAll(resultsDirectory)

        assertEquals(listOf("app", "data"), results.moduleOfEachProcess)
        assertEquals(
            setOf(
                ModuleTestClass("data", "StoreTest"),
                ModuleTestClass("app", "ScreenTest"),
                ModuleTestClass("app", "WindowTest"),
                ModuleTestClass("app", "ClockTest"),
            ),
            results.spans.mapTo(mutableSetOf()) { it.testClass },
        )
        val clockSpans = results.spans.filter { it.testClass.name == "ClockTest" }.map { it.span }
        val ranAtMillis = appRun.output.substringAfter("ClockTest ran at ").substringBefore('.').toLong()
        clockSpans.forEach { assertContains(it.startMillis..it.endMillis, ranAtMillis) }
        assertEquals(
            setOf(
                failureOf("ScreenTest", ChangeReachesTest.YES, "failsOnTheStore: lost rows"),
                failureOf("WindowTest", ChangeReachesTest.NO, "fails: two\nlines\nfailsToo: again"),
                failureOf("BrokenSetupTest", ChangeReachesTest.NO, "BrokenSetupTest: no setup"),
            ),
            results.failures.toSet(),
        )
    }

    @Test
    fun `a run that selects no test leaves a record too`() {
        sample.runTests("app", recorded + sample.affectedBy("data/src/Unused.kt"))

        assertEquals(TestResults(listOf("app"), emptyList(), emptyList()), TestResults.readAll(resultsDirectory))
    }

    @Test
    fun `after an empty change every failure is in reach`() {
        sample.runTests("app", recorded + sample.changedFiles())

        val reached = TestResults.readAll(resultsDirectory).failures.map { it.reached }
        assertEquals(List(3) { ChangeReachesTest.YES }, reached)
    }

    @Test
    fun `a run that can't tell what the change reaches says so and why`() {
        sample.runTests("app", recorded)

        TestResults.readAll(resultsDirectory).failures.forEach { failure ->
            assertEquals(ChangeReachesTest.UNKNOWN, failure.reached)
            assertContains(failure.message, "CONVENTIONS_CHANGED_FILES names no file")
        }
    }

    @Test
    fun `a test process that stops halfway leaves no results to read`() {
        sample.runTests("crash", recorded)

        assertFailsWith<IllegalStateException> { TestResults.readAll(resultsDirectory) }
    }

    @Test
    fun `a test process that fails before its first test leaves no results to read`() {
        listOf("affected", "slow").forEach { request ->
            val results = resultsRule.root.resolve(request)
            sample.runTests("app", mapOf("CONVENTIONS_TEST_RESULTS" to results.path, "CONVENTIONS_TESTS" to request))

            val failure = assertFailsWith<IllegalStateException> { TestResults.readAll(results) }
            assertContains(failure.message.orEmpty(), "did not run to their end")
        }
    }

    @Test
    fun `a folder of results that isn't there can't be read`() {
        assertFailsWith<IllegalStateException> { TestResults.readAll(resultsDirectory) }
    }

    @Test
    fun `a failed test is judged by the changes its run was selected for`() {
        sample.runTests("cleanup", recorded + sample.affectedBy("cleanup/src/Cleanup.kt"))

        assertEquals(
            listOf(ChangeReachesTest.YES),
            TestResults.readAll(resultsDirectory).failures.map { it.reached },
        )
    }

    @Test
    fun `a test that runs the JUnit launcher itself neither ends the record nor adds to it`() {
        sample.runTests("console", recorded + sample.changedFiles("console/src/Console.kt"))

        val results = TestResults.readAll(resultsDirectory)

        val nestingTest = ModuleTestClass("console", "NestingTest")
        assertEquals(listOf("console"), results.moduleOfEachProcess)
        assertEquals(setOf(nestingTest), results.spans.mapTo(mutableSetOf()) { it.testClass })
        assertEquals(
            listOf(
                FailedTestClass(
                    nestingTest,
                    ChangeReachesTest.YES,
                    "runsTheLauncher: 1 test failed inside, 0 files recorded so far",
                ),
            ),
            results.failures,
        )
    }

    @Test
    fun `two modules of the same name fail a run of affected tests`() {
        val run = sample.runTests("twin", sample.affectedBy("src/Twin.kt"))

        assertNotEquals(0, run.exitCode)
        assertContains(run.output, "These modules are all named twin")
    }

    companion object {
        @get:ClassRule
        @JvmStatic
        val dir = TemporaryFolder()

        private val everyFastTestOfApp = setOf("ScreenTest", "WindowTest", "ClockTest", "BrokenSetupTest")

        private val sample by lazy {
            ToolchainSample(
                dir.root.canonicalFile,
                mapOf(
                    "data" to emptyList(),
                    "app" to listOf("data"),
                    "crash" to emptyList(),
                    "cleanup" to emptyList(),
                    "unlisted" to emptyList(),
                    "console" to emptyList(),
                    "twin" to emptyList(),
                ),
            )
        }

        @BeforeClass
        @JvmStatic
        fun buildSample() {
            sample.write(
                "project.yaml",
                """
                modules:
                  - ./c*
                  - "{app,missing}"
                  - data
                """,
            )
            sample.write("checks/plugin.yaml")
            sample.write("checks/module.yaml")
            writeData()
            writeApp()
            writeModulesOfOneTest()
            writeConsole()
            writeTwins()
            sample.build()
        }

        private fun writeConsole() {
            sample.write("console/src/Console.kt", "class Console")
            sample.write(
                "console/test/NestingTest.kt",
                """
                import java.io.File
                import org.junit.jupiter.api.Test
                import org.junit.platform.engine.discovery.DiscoverySelectors.selectClass
                import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request
                import org.junit.platform.launcher.core.LauncherFactory
                import org.junit.platform.launcher.listeners.SummaryGeneratingListener

                class InnerCases { @Test fun fails() { error("expected by the test around it") } }

                class NestingTest {
                    @Test fun runsTheLauncher() {
                        Console()
                        val inner = SummaryGeneratingListener()
                        val innerCases = request().selectors(selectClass(InnerCases::class.java)).build()
                        LauncherFactory.create().execute(innerCases, inner)
                        val recorded = File(System.getenv("CONVENTIONS_TEST_RESULTS")).walk().count { it.isFile }
                        error("${'$'}{inner.summary.testsFailedCount} test failed inside, ${'$'}recorded files recorded so far")
                    }
                }
                """,
            )
        }

        private fun writeTwins() {
            sample.write("twin/project.yaml", "modules: [samples/twin]")
            sample.write("twin/samples/twin/module.yaml")
            sample.write("twin/src/Twin.kt", "class Twin")
            sample.write("twin/test/TwinTest.kt", testClass("TwinTest", "@Test fun works() { Twin() }"))
        }

        private fun writeData() {
            sample.write("data/src/Limit.kt", "const val LIMIT = 3")
            sample.write("data/src/Store.kt", "class Store { val rows = LIMIT }")
            sample.write("data/src/Unused.kt", "class Unused")
            sample.write("data/test/StoreTest.kt", testClass("StoreTest", "@Test fun works() { Store() }"))
        }

        private fun writeApp() {
            sample.write("app/testResources/fixture/module.yaml")
            sample.write("app/testResources/fixture/plugin.yaml")
            sample.write("app/testResources/sample/app/module.yaml")
            sample.write("app/src/Screen.kt", "class Screen { val store = Store() }")
            sample.write("app/src@jvm/Window.kt", "class Window")
            sample.write(
                "app/test/ScreenTest.kt",
                testClass("ScreenTest", """@Test fun failsOnTheStore() { Screen(); error("lost rows") }"""),
            )
            sample.write(
                "app/test/HeavyScreenTest.kt",
                testClass("HeavyScreenTest", """@org.junit.jupiter.api.Tag("heavy") @Test fun runs() { Screen() }"""),
            )
            sample.write(
                "app/test/WindowTest.kt",
                testClass(
                    "WindowTest",
                    """
                    @Test fun fails() { Window(); error("two\nlines") }
                    @Test fun failsToo() { error("again") }
                    """,
                ),
            )
            sample.write(
                "app/test/ClockTest.kt",
                testClass(
                    "ClockTest",
                    """@Test fun tells() { println("ClockTest ran at " + System.currentTimeMillis() + ".") }""",
                ),
            )
            sample.write(
                "app/test/BrokenSetupTest.kt",
                testClass(
                    "BrokenSetupTest",
                    """
                    @Test fun neverRuns() = Unit
                    companion object { @org.junit.jupiter.api.BeforeAll @JvmStatic fun setUp() { error("no setup") } }
                    """,
                ),
            )
        }

        private fun writeModulesOfOneTest() {
            sample.write("crash/src/Crash.kt", "class Crash")
            sample.write(
                "crash/test/CrashTest.kt",
                testClass("CrashTest", "@Test fun crashes() { Runtime.getRuntime().halt(1) }"),
            )
            sample.write("cleanup/src/Cleanup.kt", "class Cleanup")
            sample.write(
                "cleanup/test/CleanupTest.kt",
                testClass(
                    "CleanupTest",
                    """
                    @Test fun deletesTheListOfChanges() {
                        Cleanup()
                        java.io.File(System.getenv("CONVENTIONS_CHANGED_FILES")).delete()
                        error("deleted")
                    }
                    """,
                ),
            )
            sample.write("unlisted/src/Unlisted.kt", "class Unlisted")
            sample.write("unlisted/test/UnlistedTest.kt", testClass("UnlistedTest", "@Test fun works() { Unlisted() }"))
        }

        private fun testClass(name: String, body: String): String =
            "import org.junit.jupiter.api.Test; class $name { $body }"
    }
}
