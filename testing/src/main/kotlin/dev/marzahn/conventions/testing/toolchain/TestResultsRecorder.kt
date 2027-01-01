package dev.marzahn.conventions.testing.toolchain

import dev.marzahn.conventions.testing.selection.ChangeReachesTest
import dev.marzahn.conventions.testing.selection.FailedTestClass
import dev.marzahn.conventions.testing.selection.ModuleTestClass
import dev.marzahn.conventions.testing.selection.TestClassSpan
import dev.marzahn.conventions.testing.selection.TestFailure
import dev.marzahn.conventions.testing.selection.TestProcessResults
import dev.marzahn.conventions.testing.selection.TimeSpan
import dev.marzahn.conventions.testing.selection.message
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.support.descriptor.ClassSource
import org.junit.platform.launcher.TestExecutionListener
import org.junit.platform.launcher.TestIdentifier
import org.junit.platform.launcher.TestPlan

internal class TestResultsRecorder(
    resultsDirectory: File,
    private val testsInReach: () -> Result<TestsInReach>,
) : TestExecutionListener {
    private val module = File("").absoluteFile.name
    private val results = TestProcessResults(resultsDirectory, module)
    private val startMillisByTest = ConcurrentHashMap<TestIdentifier, Long>()
    private val spans = ConcurrentLinkedQueue<TestClassSpan>()
    private val classesWithATestRun = ConcurrentHashMap.newKeySet<ModuleTestClass>()
    private val failures = ConcurrentLinkedQueue<TestFailure>()
    private lateinit var testPlan: TestPlan

    override fun testPlanExecutionStarted(testPlan: TestPlan) {
        this.testPlan = testPlan
    }

    override fun executionStarted(test: TestIdentifier) {
        startMillisByTest[test] = System.currentTimeMillis()
    }

    override fun executionFinished(test: TestIdentifier, result: TestExecutionResult) {
        val testClass = testClassOf(test)
        if (testClass != null) {
            if (test.isTest) classesWithATestRun += testClass
            val span = TimeSpan(startMillisByTest.getValue(test), System.currentTimeMillis())
            spans += TestClassSpan(testClass, span)
        }
        if (result.status == TestExecutionResult.Status.FAILED) {
            val failure = result.throwable.orElse(null)
            failures += TestFailure(
                testClass = testClass ?: ModuleTestClass(module, test.displayName),
                testName = test.legacyReportingName,
                cause = failure?.message ?: failure?.javaClass?.name ?: "failed without a reason",
            )
        }
    }

    override fun testPlanExecutionFinished(testPlan: TestPlan) {
        results.write(
            spans = spans.filter { it.testClass in classesWithATestRun },
            failures = if (failures.isEmpty()) emptyList() else judge(failures.groupBy { it.testClass }),
        )
    }

    private fun judge(failuresByClass: Map<ModuleTestClass, List<TestFailure>>): List<FailedTestClass> {
        val reach = testsInReach()
        val whyUnknown = reach.exceptionOrNull()?.let { "\nNothing tells whether the change reaches it: $it" }.orEmpty()
        return failuresByClass.map { (testClass, failures) ->
            FailedTestClass(
                testClass = testClass,
                reached = reach.fold({ it.reached(testClass.name) }, { ChangeReachesTest.UNKNOWN }),
                message = failures.message() + whyUnknown,
            )
        }
    }

    private fun testClassOf(test: TestIdentifier): ModuleTestClass? =
        generateSequence(test) { testPlan.getParent(it).orElse(null) }
            .mapNotNull { it.source.orElse(null) as? ClassSource }
            .lastOrNull()
            ?.let { ModuleTestClass(module, it.className.substringBefore('$')) }
}
