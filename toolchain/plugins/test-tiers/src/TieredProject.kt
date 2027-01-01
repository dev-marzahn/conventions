package dev.marzahn.conventions.toolchain.tiers

import dev.marzahn.conventions.testing.selection.ChangedFiles
import dev.marzahn.conventions.testing.selection.GitCheckout
import dev.marzahn.conventions.testing.selection.TestResults
import dev.marzahn.conventions.testing.toolchain.CHANGED_FILES_VARIABLE
import dev.marzahn.conventions.testing.toolchain.RequestedTests
import dev.marzahn.conventions.testing.toolchain.TESTS_VARIABLE
import dev.marzahn.conventions.testing.toolchain.TEST_RESULTS_VARIABLE
import java.io.File

private val CHECKS_LEFT_TO_OTHER_COMMANDS = setOf("tests", "lint")

internal class TieredProject(val directory: File, private val outputDirectory: File) {
    private val cli = KotlinCli(directory)
    private val hostTests by lazy {
        hostTestsInTable(cli.outputOf("show", "modules", "--fields", "name,platforms"))
    }

    fun listChangedFiles(baseBranch: String): File {
        val changedFiles = GitCheckout(directory).changesSince(
            baseBranch = baseBranch,
            howToNameAnother = "name another branch as `baseBranch` in the module.yaml that enables the plugin",
        )
        outputDirectory.mkdirs()
        return outputDirectory.resolve("changed-files.txt").apply { writeText(ChangedFiles.format(changedFiles)) }
    }

    fun compileEverything() = compile(platformOptions = emptyList())

    fun compileHostTests() {
        if (hostTests.isNotEmpty()) compile(hostTests.platformOptions())
    }

    fun runTests(tests: RequestedTests, changedFiles: File? = null): TestResults {
        val builtTests = hostTests.filter { it.areBuiltIn(directory) }
        val resultsDirectory = outputDirectory.resolve("test-results")
        resultsDirectory.deleteRecursively()
        resultsDirectory.mkdirs()
        val passed = builtTests.isEmpty() || cli.succeeds(
            arguments = listOf("test") + builtTests.platformOptions(),
            environment = listOfNotNull(
                tests.value?.let { TESTS_VARIABLE to it },
                changedFiles?.let { CHANGED_FILES_VARIABLE to it.path },
                TEST_RESULTS_VARIABLE to resultsDirectory.path,
            ).toMap(),
        )
        val results = TestResults.readAll(resultsDirectory)
        failIfARecordIsMissing(builtTests, results)
        val noTestRan = results.spans.isEmpty() && results.failures.isEmpty()
        check(passed || noTestRan || results.failures.isNotEmpty()) {
            "`./kotlin test` failed, but no test did. The reason is above."
        }
        if (noTestRan) println("There was no test to run, which is not a failure.")
        return results
    }

    fun runChecksOfPlugins(): Boolean {
        val checks = cli.outputOf("show", "checks", "--format", "plain").lines().filter { it.isNotBlank() }
        val checksOfPlugins = checks - CHECKS_LEFT_TO_OTHER_COMMANDS
        return checksOfPlugins.isEmpty() || cli.succeeds(listOf("check") + checksOfPlugins)
    }

    private fun compile(platformOptions: List<String>) =
        check(cli.succeeds(listOf("build") + platformOptions)) { "`./kotlin build` failed. The reason is above." }

    private fun failIfARecordIsMissing(builtTests: List<HostTests>, results: TestResults) {
        val recordsByModule = results.moduleOfEachProcess.groupingBy { it }.eachCount()
        val incomplete = builtTests.groupBy { it.module }
            .filter { (module, tests) -> recordsByModule.getOrDefault(module, 0) < tests.size }
            .map { (module, tests) -> "$module (${tests.joinToString { it.platform.option }})" }
        check(incomplete.isEmpty()) {
            "Not every test run of these modules left a record: ${incomplete.joinToString()}. Either the process " +
                "ended before its first test, or the artifact `testing` is missing in the module's test " +
                "dependencies. Without it, heavy tests run among the fast ones. A multiplatform module names it " +
                "under `test-dependencies@jvm` and under `test-dependencies@android`."
        }
    }
}

private fun List<HostTests>.platformOptions(): List<String> =
    map { it.platform }.distinct().flatMap { listOf("--platform", it.option) }
