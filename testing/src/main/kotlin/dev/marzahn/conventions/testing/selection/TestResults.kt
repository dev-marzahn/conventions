package dev.marzahn.conventions.testing.selection

import java.io.File
import java.nio.file.Files
import java.util.UUID

private const val TIMES_WRITTEN_LAST = "times.txt"
private const val FAILURE_FILE_PREFIX = "failure-"

enum class ChangeReachesTest { YES, NO, UNKNOWN }

data class FailedTestClass(val testClass: ModuleTestClass, val reached: ChangeReachesTest, val message: String)

data class TestResults(
    val moduleOfEachProcess: List<String>,
    val spans: List<TestClassSpan>,
    val failures: List<FailedTestClass>,
) {
    companion object {
        fun readAll(directory: File): TestResults {
            val records = checkNotNull(directory.listFiles()) { "There is no folder of test results at $directory." }
            val results = records.sorted().map(::readOneProcess)
            return TestResults(
                moduleOfEachProcess = results.flatMap { it.moduleOfEachProcess },
                spans = results.flatMap { it.spans },
                failures = results.flatMap { it.failures },
            )
        }

        private fun readOneProcess(directory: File): TestResults {
            val times = directory.resolve(TIMES_WRITTEN_LAST)
            check(times.exists()) { "The tests that write to $directory did not run to their end." }
            val lines = times.readLines()
            val module = lines.first()
            return TestResults(
                moduleOfEachProcess = listOf(module),
                spans = lines.drop(1).map { line ->
                    val (startMillis, endMillis, name) = line.split('\t')
                    TestClassSpan(ModuleTestClass(module, name), TimeSpan(startMillis.toLong(), endMillis.toLong()))
                },
                failures = directory.listFiles { file -> file.name.startsWith(FAILURE_FILE_PREFIX) }.orEmpty().sorted()
                    .map { parseFailure(module, it.readText()) },
            )
        }

        private fun parseFailure(module: String, text: String): FailedTestClass {
            val (reached, name) = text.substringBefore('\n').split('\t', limit = 2)
            return FailedTestClass(
                testClass = ModuleTestClass(module, name),
                reached = ChangeReachesTest.valueOf(reached),
                message = text.substringAfter('\n'),
            )
        }
    }
}

class TestProcessResults(resultsOfAllProcesses: File, private val module: String) {
    private val directory = resultsOfAllProcesses.resolve("$module-${UUID.randomUUID()}")
        .also { Files.createDirectories(it.toPath()) }

    fun write(spans: List<TestClassSpan>, failures: List<FailedTestClass>) {
        failures.forEachIndexed { index, (testClass, reached, message) ->
            directory.resolve("$FAILURE_FILE_PREFIX$index.txt").writeText("$reached\t${testClass.name}\n$message")
        }
        val times = spans.joinToString("") { (testClass, span) ->
            listOf(span.startMillis, span.endMillis, testClass.name).joinToString("\t", postfix = "\n")
        }
        directory.resolve(TIMES_WRITTEN_LAST).writeText("$module\n$times")
    }
}
