package dev.marzahn.conventions.toolchain.tiers

import dev.marzahn.conventions.testing.toolchain.CHANGED_FILES_VARIABLE
import dev.marzahn.conventions.testing.toolchain.TESTS_VARIABLE
import dev.marzahn.conventions.testing.toolchain.TEST_RESULTS_VARIABLE
import java.io.File

private const val RUNTIME_OF_THE_OUTER_CLI = "KOTLIN_CLI_RUNTIME"
private val NOT_INHERITED =
    setOf(RUNTIME_OF_THE_OUTER_CLI, TESTS_VARIABLE, CHANGED_FILES_VARIABLE, TEST_RESULTS_VARIABLE)

internal class KotlinCli(private val projectDirectory: File) {
    private val script = projectDirectory.resolve(if (File.separatorChar == '\\') "kotlin.bat" else "kotlin").path

    fun succeeds(arguments: List<String>, environment: Map<String, String> = emptyMap()): Boolean =
        prepare(arguments, environment).inheritIO().start().waitFor() == 0

    fun outputOf(vararg arguments: String): String {
        val process = prepare(arguments.asList(), environment = emptyMap())
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
        process.outputStream.close()
        val output = process.inputStream.reader().readText()
        check(process.waitFor() == 0) { "`./kotlin ${arguments.joinToString(" ")}` failed: $output" }
        return output
    }

    private fun prepare(arguments: List<String>, environment: Map<String, String>): ProcessBuilder =
        ProcessBuilder(listOf(script) + arguments).directory(projectDirectory).apply {
            environment().keys.removeAll(NOT_INHERITED)
            environment().putAll(environment)
        }
}
