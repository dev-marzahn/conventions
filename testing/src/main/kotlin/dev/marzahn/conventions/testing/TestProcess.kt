package dev.marzahn.conventions.testing

import dev.marzahn.conventions.testing.toolchain.RequestedTestProcess
import java.io.File
import java.io.IOException
import java.io.UncheckedIOException
import java.time.Duration
import org.junit.platform.engine.Filter
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.launcher.TestExecutionListener

internal interface TestProcess {
    val selection: Filter<TestDescriptor>
    val fastTestLimit: Duration?
    val recorder: TestExecutionListener?

    companion object {
        @JvmStatic
        val current: TestProcess by lazy {
            val startedByGradle = System.getProperty("org.gradle.test.worker") != null
            if (startedByGradle) GradleTestProcess else RequestedTestProcess(System.getenv())
        }
    }
}

private object GradleTestProcess : TestProcess {
    override val selection: Filter<TestDescriptor>
        get() {
            val selectionFile = System.getProperty(SELECTED_TESTS_PROPERTY) ?: return Filter.composeFilters()
            return TestClassFilter(lazyOf(readClassNames(File(selectionFile))))
        }

    override val fastTestLimit: Duration? get() = fastTestLimitFromProperty()

    override val recorder: TestExecutionListener? = null

    private fun readClassNames(selectionFile: File): Set<String> =
        try {
            selectionFile.readLines().toSet()
        } catch (failure: IOException) {
            throw UncheckedIOException(
                "Cannot read the test selection ${selectionFile.absolutePath} named by the system property " +
                    SELECTED_TESTS_PROPERTY,
                failure,
            )
        }
}

internal fun fastTestLimitFromProperty(): Duration? =
    System.getProperty(FAST_TEST_LIMIT_PROPERTY)?.toLong()?.let(Duration::ofSeconds)
