package dev.marzahn.conventions.toolchain.tiers

import dev.marzahn.conventions.testing.selection.GitCheckout
import dev.marzahn.conventions.testing.selection.TestResults
import dev.marzahn.conventions.testing.selection.TestRun
import dev.marzahn.conventions.testing.selection.describeP90Of
import dev.marzahn.conventions.testing.toolchain.RequestedTests
import java.io.File
import java.io.IOException
import org.jetbrains.amper.plugins.Configurable
import org.jetbrains.amper.plugins.TaskAction

@Configurable
interface TestTiersSettings {
    val baseBranch: String get() = "HEAD"
}

@TaskAction
fun affectedCheck(projectFolder: String, outputFolder: String, baseBranch: String) {
    val project = TieredProject(File(projectFolder), File(outputFolder))
    val changedFiles = project.listChangedFiles(baseBranch)
    project.compileEverything()
    val results = project.runTests(RequestedTests.AFFECTED, changedFiles)
    reportTestTime(GitCheckout(project.directory), results)
    failIfAny(results.failures)
}

@TaskAction
fun fastCheck(projectFolder: String, outputFolder: String, baseBranch: String) {
    val project = TieredProject(File(projectFolder), File(outputFolder))
    val isCi = System.getenv("CI").toBoolean()
    if (isCi) project.checkOnCi(baseBranch) else project.checkLocally()
}

@TaskAction
fun heavyTests(projectFolder: String, outputFolder: String) {
    val project = TieredProject(File(projectFolder), File(outputFolder))
    project.compileHostTests()
    failIfAny(project.runTests(RequestedTests.HEAVY).failures)
}

internal fun TieredProject.checkLocally() {
    compileEverything()
    val results = runTests(RequestedTests.FAST)
    val checksPassed = runChecksOfPlugins()
    failIfAny(results.failures)
    check(checksPassed) { CHECKS_FAILED }
}

internal fun TieredProject.checkOnCi(baseBranch: String) {
    val verdict = FailureVerdict(directory)
    verdict.forgetLastRun()
    val changedFiles = runCatching { listChangedFiles(baseBranch) }
    compileEverything()
    val failures = runTests(RequestedTests.FAST, changedFiles.getOrNull()).failures
    changedFiles.onFailure { whyUnknown ->
        check(failures.isEmpty()) { "${describe(failures)}\n${whyUnknown.message}" }
    }
    verdict.write(failures)
    check(runChecksOfPlugins()) { CHECKS_FAILED }
}

private const val CHECKS_FAILED = "A check failed. Its findings are above."

private fun reportTestTime(checkout: GitCheckout, results: TestResults) {
    val history = checkout.testRunHistory()
    try {
        TestRun.of(results.spans)?.let(history::add)
    } catch (failure: IOException) {
        println("The test time of this run is not kept: ${failure.message}")
    }
    println(describeP90Of(history.latest()))
}
