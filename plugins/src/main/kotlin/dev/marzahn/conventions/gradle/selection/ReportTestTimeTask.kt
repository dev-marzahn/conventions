package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.testing.selection.ModuleTestClass
import dev.marzahn.conventions.testing.selection.TestClassSpan
import dev.marzahn.conventions.testing.selection.TestRun
import dev.marzahn.conventions.testing.selection.TestRunHistory
import dev.marzahn.conventions.testing.selection.TimeSpan
import dev.marzahn.conventions.testing.selection.describeP90Of
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult

internal abstract class TestTimes : BuildService<BuildServiceParameters.None> {
    private val spans = ConcurrentLinkedQueue<TestClassSpan>()

    fun record(span: TestClassSpan) {
        spans += span
    }

    fun testRun(): TestRun? = TestRun.of(spans)
}

internal class TestTimeRecorder(private val module: String, private val testTimes: TestTimes) : TestListener {
    override fun beforeSuite(suite: TestDescriptor) = Unit

    override fun beforeTest(testDescriptor: TestDescriptor) = Unit

    override fun afterSuite(suite: TestDescriptor, result: TestResult) = record(suite, result)

    override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) = record(testDescriptor, result)

    private fun record(test: TestDescriptor, result: TestResult) {
        val className = test.className ?: return
        if (result.testCount == result.skippedTestCount) return
        val testClass = ModuleTestClass(module, className.substringBefore('$'))
        testTimes.record(TestClassSpan(testClass, TimeSpan(result.startTime, result.endTime)))
    }
}

@UntrackedTask(because = "Every run says what the p90 is, even when no test has to run again.")
internal abstract class ReportTestTimeTask : DefaultTask() {
    @get:ServiceReference
    abstract val testTimes: Property<TestTimes>

    @get:Internal
    abstract val historyDirectory: DirectoryProperty

    @TaskAction
    fun report() {
        val history = TestRunHistory(historyDirectory.get().asFile)
        try {
            testTimes.get().testRun()?.let(history::add)
        } catch (failure: IOException) {
            logger.warn("The test time of this run is not kept: ${failure.message}")
        }
        logger.lifecycle(describeP90Of(history.latest()))
    }
}
