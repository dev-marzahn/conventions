package dev.marzahn.conventions.gradle.selection

import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import org.gradle.api.GradleException

internal const val RECORD_TEST_DURATIONS = "recordTestDurations"

private const val COLUMNS = 3
private val DURATION_OF_AN_UNRECORDED_TEST = 300.milliseconds

internal data class ModuleTest(val module: String, val testClass: String)

internal class TestDurations(private val recorded: Map<ModuleTest, Duration>) {
    operator fun get(test: ModuleTest): Duration = recorded[test] ?: DURATION_OF_AN_UNRECORDED_TEST

    fun writeTo(file: File) {
        val lines = recorded.map { (test, duration) ->
            listOf(test.module, test.testClass, duration.inWholeMilliseconds).joinToString("\t", postfix = "\n")
        }
        file.writeText(lines.sorted().joinToString(""))
    }

    companion object {
        fun readIfRecorded(file: File): TestDurations =
            TestDurations(if (file.exists()) file.readLines().associate { recordOn(it, file) } else emptyMap())

        private fun recordOn(line: String, file: File): Pair<ModuleTest, Duration> {
            val columns = line.split('\t')
            val milliseconds = columns.last().toLongOrNull()
            if (columns.size != COLUMNS || milliseconds == null) {
                throw GradleException(
                    "${file.name} holds a module, a test class and its milliseconds on each line, but one is " +
                        "\"$line\". Fix it, or write the file again with `./gradlew $RECORD_TEST_DURATIONS`.",
                )
            }
            val (module, testClass) = columns
            return ModuleTest(module, testClass) to milliseconds.milliseconds
        }
    }
}
