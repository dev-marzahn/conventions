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
    TieredProject(File(projectFolder), File(outputFolder)).checkAffected(baseBranch)
}

@TaskAction
fun fastCheck(projectFolder: String, outputFolder: String, baseBranch: String) {
    TieredProject(File(projectFolder), File(outputFolder)).checkFast(baseBranch, DetektScope.WHOLE_MODULES, isCi())
}

@TaskAction
fun pullRequestCheck(projectFolder: String, outputFolder: String, baseBranch: String) {
    TieredProject(File(projectFolder), File(outputFolder)).checkFast(baseBranch, DetektScope.CHANGED_FILES, isCi())
}

@TaskAction
fun heavyTests(projectFolder: String, outputFolder: String) {
    val project = TieredProject(File(projectFolder), File(outputFolder))
    project.compileHostTests()
    failIfAny(project.runTests(RequestedTests.HEAVY).failures)
}

private fun isCi(): Boolean = System.getenv("CI").toBoolean()

internal enum class DetektScope { WHOLE_MODULES, CHANGED_FILES }

internal fun TieredProject.checkFast(baseBranch: String, detektScope: DetektScope, isCi: Boolean) {
    if (isCi) FailureVerdict(directory).forgetLastRun()
    val changedFiles by lazy { runCatching { listChangedFiles(baseBranch) } }
    val checks = when (detektScope) {
        DetektScope.WHOLE_MODULES -> ChecksOfPlugins.OnWholeModules
        DetektScope.CHANGED_FILES -> ChecksOfPlugins.WithDetektOn(changedFiles.getOrThrow())
    }
    if (isCi) checkOnCi(changedFiles, checks) else checkLocally(checks)
}

internal fun TieredProject.checkAffected(baseBranch: String) {
    val changedFiles = listChangedFiles(baseBranch)
    compileEverything()
    val results = runTests(RequestedTests.AFFECTED, changedFiles)
    reportTestTime(GitCheckout(directory), results)
    val detektPassed = runDetektOn(changedFiles)
    failIfAny(results.failures)
    check(detektPassed) { "Detekt failed on the changed files. Its findings are above." }
}

private fun TieredProject.checkLocally(checks: ChecksOfPlugins) {
    compileEverything()
    val results = runTests(RequestedTests.FAST)
    val checksPassed = runChecks(checks)
    failIfAny(results.failures)
    check(checksPassed) { CHECKS_FAILED }
}

private fun TieredProject.checkOnCi(changedFiles: Result<File>, checks: ChecksOfPlugins) {
    compileEverything()
    val failures = runTests(RequestedTests.FAST, changedFiles.getOrNull()).failures
    changedFiles.onFailure { whyUnknown ->
        check(failures.isEmpty()) { "${describe(failures)}\n${whyUnknown.message}" }
    }
    FailureVerdict(directory).write(failures)
    check(runChecks(checks)) { CHECKS_FAILED }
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
