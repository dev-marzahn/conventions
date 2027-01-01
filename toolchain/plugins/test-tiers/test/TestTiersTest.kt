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

    private fun assertFailsSaying(text: String, block: () -> Unit) =
        assertContains(assertFailsWith<IllegalStateException> { block() }.message.orEmpty(), text)

    @Test
    fun `only the platforms with unit tests are tested`() {
        fake.record("shared", listOf("SharedTest"))
        fake.record("shared", listOf("SharedTest"))

        fake.project.checkLocally()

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

        fake.project.checkLocally()

        assertEquals(listOf("build"), fake.commands)
    }

    @Test
    fun `the toolchain's warnings above its lists are taken for neither checks nor modules`() {
        repeat(2) { fake.record("shared", listOf("SharedTest")) }
        fake.printWarningsAbove("checks.txt")
        fake.printWarningsAbove("modules.txt")

        fake.project.checkLocally()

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

        assertFailsSaying("shared: OutOfReachTest\n    loads: too slow") { fake.project.checkLocally() }

        assertContains(fake.commands, "check detekt:detekt")
    }

    @Test
    fun `on CI failed tests are left to the verdict, and a test counts if a change may reach it`() {
        fake.commitAsDefaultBranch()
        recordFailures()

        fake.project.checkOnCi("HEAD")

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
        assertFailsSaying("`git") { fake.project.checkOnCi("HEAD") }

        fake.commitAsDefaultBranch()
        assertFailsSaying("origin/gone have no merge base here") { fake.project.checkOnCi("gone") }
        assertFailsSaying("shared: OutOfReachTest\n    loads: too slow") { fake.project.checkOnCi("gone") }

        fake.fail("test", "check")
        assertFailsSaying("A check failed") { fake.project.checkOnCi("HEAD") }

        fake.fail("build")
        assertFailsSaying("`./kotlin build` failed") { fake.project.checkOnCi("HEAD") }
        assertFalse(verdict.exists(), "the verdict of the last run is still there")
    }
}
