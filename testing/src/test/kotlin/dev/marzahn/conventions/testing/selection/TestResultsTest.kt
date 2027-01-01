package dev.marzahn.conventions.testing.selection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TestResultsTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `the time between a class's runs on two platforms counts for the whole run, but not for the class`() {
        val storeTest = ModuleTestClass("data", "StoreTest")
        val slowTest = ModuleTestClass("data", "SlowTest")
        listOf(
            listOf(
                TestClassSpan(storeTest, TimeSpan(0, 1_000)),
                TestClassSpan(slowTest, TimeSpan(1_000, 21_000)),
            ),
            listOf(TestClassSpan(storeTest, TimeSpan(30_000, 31_000))),
        ).forEach { TestProcessResults(dir.root, "data").write(it, failures = emptyList()) }

        val run = TestRun.of(TestResults.readAll(dir.root).spans)

        assertEquals(31.seconds, run?.span?.duration)
        assertEquals(
            listOf(TestClassTime(slowTest, 20.seconds), TestClassTime(storeTest, 2.seconds)),
            run?.slowestClasses,
        )
    }
}
