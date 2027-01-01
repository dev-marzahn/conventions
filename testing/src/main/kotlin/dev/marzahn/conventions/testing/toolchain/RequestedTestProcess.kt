package dev.marzahn.conventions.testing.toolchain

import dev.marzahn.conventions.testing.DEFAULT_FAST_TEST_LIMIT_SECONDS
import dev.marzahn.conventions.testing.HEAVY_CATEGORY
import dev.marzahn.conventions.testing.HEAVY_TAG
import dev.marzahn.conventions.testing.TestClassFilter
import dev.marzahn.conventions.testing.TestProcess
import dev.marzahn.conventions.testing.fastTestLimitFromProperty
import java.io.File
import java.time.Duration
import org.junit.platform.engine.Filter
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.launcher.TagFilter
import org.junit.platform.launcher.TestExecutionListener

private const val TESTS = "CONVENTIONS_TESTS"
private const val CHANGED_FILES = "CONVENTIONS_CHANGED_FILES"
private const val TEST_RESULTS = "CONVENTIONS_TEST_RESULTS"

private enum class RequestedTests(val value: String?) {
    FAST(null),
    AFFECTED("affected"),
    HEAVY("heavy"),
}

internal class RequestedTestProcess(environment: Map<String, String>) : TestProcess {
    private val testsInReach: Result<TestsInReach> by lazy {
        runCatching {
            val changedFiles = environment[CHANGED_FILES]
                ?: error("$CHANGED_FILES names no file, so nothing tells what changed.")
            TestsInReach.of(File(changedFiles))
        }
    }

    override val recorder: TestExecutionListener? =
        environment[TEST_RESULTS]?.let { TestResultsRecorder(File(it)) { testsInReach } }

    private val tests = RequestedTests.entries.singleOrNull { it.value == environment[TESTS] }
        ?: error("$TESTS is ${environment[TESTS]}. Set it to affected or heavy, or unset it for the fast tests.")

    override val selection: Filter<TestDescriptor> = when (tests) {
        RequestedTests.FAST -> fastTests()
        RequestedTests.AFFECTED -> Filter.composeFilters(
            fastTests(),
            TestClassFilter(lazy { testsInReach.getOrThrow().testClasses }),
        )
        RequestedTests.HEAVY -> TagFilter.includeTags(HEAVY_TAG, HEAVY_CATEGORY)
    }

    override val fastTestLimit: Duration? = when {
        tests == RequestedTests.HEAVY || environment["CI"].toBoolean() -> null
        else -> fastTestLimitFromProperty() ?: Duration.ofSeconds(DEFAULT_FAST_TEST_LIMIT_SECONDS.toLong())
    }

    private fun fastTests(): Filter<TestDescriptor> = TagFilter.excludeTags(HEAVY_TAG, HEAVY_CATEGORY)
}
