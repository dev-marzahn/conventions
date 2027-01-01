package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.testing.selection.ModuleTestClass
import dev.marzahn.conventions.testing.selection.TestClassTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestFailure
import org.gradle.api.tasks.testing.TestResult
import org.gradle.kotlin.dsl.registerIfAbsent
import org.gradle.testfixtures.ProjectBuilder

private class ClassSuite(private val className: String) : TestDescriptor {
    override fun getName() = className
    override fun getDisplayName() = className
    override fun getClassName() = className
    override fun isComposite() = true
    override fun getParent(): TestDescriptor? = null
}

private class SuiteResult(private val seconds: IntRange, private val tests: Long, private val skipped: Long) :
    TestResult {
    override fun getResultType() = TestResult.ResultType.SUCCESS
    override fun getException(): Throwable? = null
    override fun getExceptions() = emptyList<Throwable>()
    override fun getFailures() = emptyList<TestFailure>()
    override fun getAssumptionFailure(): TestFailure? = null
    override fun getStartTime() = seconds.first * 1_000L
    override fun getEndTime() = seconds.last * 1_000L
    override fun getTestCount() = tests
    override fun getSuccessfulTestCount() = tests - skipped
    override fun getFailedTestCount() = 0L
    override fun getSkippedTestCount() = skipped
}

class TestTimeRecorderTest {
    private val testTimes = ProjectBuilder.builder().build()
        .gradle.sharedServices.registerIfAbsent("testTimes", TestTimes::class).get()
    private val recorder = TestTimeRecorder(":data", testTimes)

    private fun finish(testClass: String, seconds: IntRange, tests: Long = 2, skipped: Long = 0) =
        recorder.afterSuite(ClassSuite(testClass), SuiteResult(seconds, tests, skipped))

    @Test
    fun `a nested class counts with its outer one, and a class whose tests were all skipped takes no time`() {
        finish("StoreTest${'$'}Empty", seconds = 10..12)
        finish("StoreTest", seconds = 11..15, skipped = 1)
        finish("RowTest", seconds = 15..16)
        finish("SkippedTest", seconds = 0..90, skipped = 2)

        val run = testTimes.testRun()

        assertEquals(6.seconds, run?.span?.duration)
        assertEquals(
            listOf(
                TestClassTime(ModuleTestClass(":data", "StoreTest"), 5.seconds),
                TestClassTime(ModuleTestClass(":data", "RowTest"), 1.seconds),
            ),
            run?.slowestClasses,
        )
    }

    @Test
    fun `a static nested class counts with its outer one, without the time of the classes that ran between them`() {
        finish("StoreTest", seconds = 0..1)
        finish("SlowTest", seconds = 1..21)
        finish("StoreTest${'$'}Empty", seconds = 30..31)

        assertEquals(
            listOf(
                TestClassTime(ModuleTestClass(":data", "SlowTest"), 20.seconds),
                TestClassTime(ModuleTestClass(":data", "StoreTest"), 2.seconds),
            ),
            testTimes.testRun()?.slowestClasses,
        )
    }
}
