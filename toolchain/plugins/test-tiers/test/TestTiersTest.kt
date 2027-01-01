package dev.marzahn.conventions.toolchain.tiers

import dev.marzahn.conventions.testing.selection.ChangeReachesTest
import dev.marzahn.conventions.testing.selection.FailedTestClass
import dev.marzahn.conventions.testing.selection.ModuleTestClass
import dev.marzahn.conventions.testing.selection.TestResults
import dev.marzahn.conventions.testing.toolchain.RequestedTests
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir

class TestTiersTest {
    @TempDir
    lateinit var directory: File

    private lateinit var fake: FakeProject
    private val verdict get() = directory.resolve("build/flaky-tests/verdict.json")

    @BeforeEach
    fun createProject() {
        fake = FakeProject(directory)
    }

    private fun failure(name: String, reached: ChangeReachesTest, message: String) =
        FailedTestClass(ModuleTestClass("shared", name), reached, message)

    private fun recordFailures() {
        fake.record(
            "shared",
            classes = listOf("InReachTest", "OutOfReachTest"),
            failures = listOf(
                failure("InReachTest", ChangeReachesTest.YES, "saves: lost \"rows\""),
                failure("OutOfReachTest", ChangeReachesTest.NO, "loads: too slow"),
            ),
        )
        fake.record(
            "shared",
            classes = listOf("InReachTest", "OddTest"),
            failures = listOf(
                failure("InReachTest", ChangeReachesTest.NO, "saves: lost \"rows\""),
                failure("OddTest", ChangeReachesTest.UNKNOWN, "starts: no setup"),
            ),
        )
        fake.fail("test")
    }

    private fun checkLocally() = fake.project.checkFast("HEAD", DetektScope.WHOLE_MODULES, isCi = false)

    private fun checkOnCi(baseBranch: String) =
        fake.project.checkFast(baseBranch, DetektScope.WHOLE_MODULES, isCi = true)

    private fun assertFailsSaying(text: String, block: () -> Unit) =
        assertContains(assertFailsWith<IllegalStateException> { block() }.message.orEmpty(), text)

    @Test
    fun `only the platforms with unit tests are tested`() {
        fake.record("shared", listOf("SharedTest"))
        fake.record("shared", listOf("SharedTest"))

        checkLocally()

        assertEquals(
            listOf("build", "test --platform jvm --platform android", "check detekt:detekt"),
            fake.commands,
        )
    }

    @Test
    fun `a run without a test passes, although the toolchain fails it`() {
        repeat(2) { fake.record("shared") }
        fake.fail("test")

        assertEquals(
            TestResults(listOf("shared", "shared"), emptyList(), emptyList()),
            fake.project.runTests(RequestedTests.AFFECTED),
        )
    }

    @Test
    fun `a project without a unit test passes`() {
        directory.resolve("build/artifacts").deleteRecursively()
        fake.write("checks.txt", "tests")

        checkLocally()

        assertEquals(listOf("build"), fake.commands)
    }

    @Test
    fun `the toolchain's warnings above its lists are taken for neither checks nor modules`() {
        repeat(2) { fake.record("shared", listOf("SharedTest")) }
        fake.printWarningsAbove("checks.txt")
        fake.printWarningsAbove("modules.txt")

        checkLocally()

        assertEquals(
            listOf("build", "test --platform jvm --platform android", "check detekt:detekt"),
            fake.commands,
        )
    }

    @Test
    fun `a test process that left no record fails the run, and so does one that stopped halfway`() {
        fake.record("shared")
        fake.fail("test")
        assertFailsSaying("these modules left a record: shared (jvm, android)") {
            fake.project.runTests(RequestedTests.FAST)
        }

        fake.recordUnfinished("shared")
        assertFailsSaying("did not run to their end") { fake.project.runTests(RequestedTests.FAST) }
    }

    @Test
    fun `a failed test run without a failed test fails`() {
        repeat(2) { fake.record("shared", listOf("SharedTest")) }
        fake.fail("test")

        assertFailsSaying("`./kotlin test` failed, but no test did") { fake.project.runTests(RequestedTests.FAST) }
    }

    @Test
    fun `failed tests fail the check and are named, after the other checks ran`() {
        recordFailures()

        assertFailsSaying("shared: OutOfReachTest\n    loads: too slow") { checkLocally() }

        assertContains(fake.commands, "check detekt:detekt")
    }

    @Test
    fun `the affected check runs detekt on the changed Kotlin files, also after a failed test, and fails with it`() {
        fake.commitAsDefaultBranch()
        fake.write("shared/src/Store.kt", "")
        fake.write("shared/module.yaml", "")
        recordFailures()

        assertFailsSaying("shared: OutOfReachTest\n    loads: too slow") { fake.project.checkAffected("HEAD") }

        assertEquals("shared/src/Store.kt", directory.resolve("build/detekt/listed-files.txt").readText())
        fake.fail("do")
        assertFailsSaying("shared: OutOfReachTest\n    loads: too slow") { fake.project.checkAffected("HEAD") }
        directory.resolve("records").deleteRecursively()
        repeat(2) { fake.record("shared", listOf("SharedTest")) }
        assertFailsSaying("Detekt failed on the changed files") { fake.project.checkAffected("HEAD") }
    }

    @Test
    fun `the affected check runs no detekt without a changed Kotlin file or without the detekt plugin`() {
        fake.commitAsDefaultBranch()
        repeat(2) { fake.record("shared", listOf("SharedTest")) }
        fake.project.checkAffected("HEAD")

        fake = FakeProject(directory)
        fake.write("shared/src/Store.kt", "")
        fake.write("checks.txt", "lint\ntests")
        fake.project.checkAffected("HEAD")

        assertFalse(fake.commands.any { it.startsWith("do") })
    }

    @Test
    fun `a pull request's check runs every fast test, and detekt only on the changed Kotlin files`() {
        fake.commitAsDefaultBranch()
        fake.write("checks.txt", "copy-paste:copy-paste\ndetekt:detekt\nlint\ntests")
        fake.write("shared/src/Store.kt", "")
        recordFailures()
        fun check() = fake.project.checkFast("HEAD", DetektScope.CHANGED_FILES, isCi = true)

        check()

        assertEquals(
            listOf(
                "build",
                "test --platform jvm --platform android",
                "check copy-paste:copy-paste",
                "do detekt:detektListedFiles",
            ),
            fake.commands,
        )
        listOf("check", "do").forEach { failing ->
            fake.fail("test", failing)
            assertFailsSaying("A check failed") { check() }
        }
        assertEquals(3, fake.commands.count { it.startsWith("do") }, "a failed check kept detekt from running")
    }

    @Test
    fun `a pull request's check that can't tell what changed fails before it builds`() {
        fake.commitAsDefaultBranch()

        listOf(true, false).forEach { isCi ->
            assertFailsSaying("origin/gone have no merge base here") {
                fake.project.checkFast("gone", DetektScope.CHANGED_FILES, isCi)
            }
        }

        assertFalse(directory.resolve("commands.txt").exists(), "the toolchain ran")
    }

    @Test
    fun `on CI failed tests are left to the verdict, and a test counts if a change may reach it`() {
        fake.commitAsDefaultBranch()
        recordFailures()

        checkOnCi("HEAD")

        assertEquals(
            """{"failures":[""" +
                """{"test":"InReachTest","reachable":true,"message":"saves: lost \"rows\""},""" +
                """{"test":"OddTest","reachable":true,"message":"starts: no setup"},""" +
                """{"test":"OutOfReachTest","reachable":false,"message":"loads: too slow"}]}""",
            verdict.readText(),
        )
    }

    @Test
    fun `on CI a failed check, build or git still fails`() {
        recordFailures()
        assertFailsSaying("`git") { checkOnCi("HEAD") }

        fake.commitAsDefaultBranch()
        assertFailsSaying("origin/gone have no merge base here") { checkOnCi("gone") }
        assertFailsSaying("shared: OutOfReachTest\n    loads: too slow") { checkOnCi("gone") }

        fake.fail("test", "check")
        assertFailsSaying("A check failed") { checkOnCi("HEAD") }

        fake.fail("build")
        assertFailsSaying("`./kotlin build` failed") { checkOnCi("HEAD") }
        assertFalse(verdict.exists(), "the verdict of the last run is still there")
    }
}
