package dev.marzahn.conventions.rules

import dev.detekt.api.Issue
import dev.detekt.tooling.api.DetektCli
import dev.detekt.tooling.api.IssuesFound
import java.io.File
import org.junit.rules.TemporaryFolder

internal fun detektFindings(input: File, config: File, vararg libraries: Class<*>) =
    detektFindings(input, config, libraries.map { it.library })

internal fun TemporaryFolder.source(set: String, name: String, code: String, module: String = "") {
    val base = if (module.isEmpty()) root else root.resolve(module)
    val file = base.resolve("src/$set/kotlin/$name.kt")
    file.parentFile.mkdirs()
    file.writeText(code.trimIndent())
}

internal fun TemporaryFolder.findings(
    ruleId: String,
    vararg libraries: Class<*>,
    overrides: File? = null,
): List<String> = findingsByRule(setOf(ruleId), *libraries, overrides = overrides)[ruleId].orEmpty()

internal fun TemporaryFolder.findingsByRule(
    ruleIds: Set<String>,
    vararg libraries: Class<*>,
    overrides: File? = null,
): Map<String, List<String>> {
    val configs = listOfNotNull(System.getProperty("conventions.sharedConfig"), overrides?.path)
    val args = configs.flatMap { listOf("--config", it) } + "--build-upon-default-config"
    return detekt(root, args, libraries.map { it.library })
        .filter { it.ruleInstance.id in ruleIds }
        .groupBy { it.ruleInstance.id }
        .mapValues { (_, issues) ->
            issues.map { it.entity.location }
                .sortedWith(compareBy({ it.path }, { it.source.line }))
                .map { it.path.toFile().readLines()[it.source.line - 1].trim() }
        }
}

internal fun TemporaryFolder.unresolvedCode(): List<String> {
    val sharedConfig = System.getProperty("conventions.sharedConfig")
    val args = listOf("--config", sharedConfig, "--run-rule", "conventions:UnresolvedCode")
    return runDetekt(root, args + fullAnalysis(emptyList())).issues
        .sortedWith(compareBy({ it.location.path }, { it.location.source.line }, { it.location.source.column }))
        .map { "${it.location.path.fileName}:${it.location.source.line}: ${it.message}" }
}

internal fun detektFindings(input: File, config: File, libraries: List<File>) =
    detekt(input, listOf("--config", config.path, "--disable-default-rulesets"), libraries)

private fun detekt(input: File, configArgs: List<String>, libraries: List<File>): List<Issue> {
    val analysisArgs = if (libraries.isEmpty()) emptyList() else fullAnalysis(libraries)
    val run = runDetekt(input, configArgs + analysisArgs)
    check("compiler error" !in run.output) { run.output }
    return run.issues
}

private val Class<*>.library get() = File(protectionDomain.codeSource.location.toURI())

private fun fullAnalysis(libraries: List<File>): List<String> {
    val classpath = (libraries + Unit::class.java.library).joinToString(File.pathSeparator) { it.path }
    return listOf("--analysis-mode", "full", "--classpath", classpath)
}

private class DetektRun(val issues: List<Issue>, val output: String)

private fun runDetekt(input: File, args: List<String>): DetektRun {
    val output = StringBuilder()
    val allArgs = listOf("--input", input.path, "--debug") + args
    val result = DetektCli.load().run(allArgs.toTypedArray(), output, output)
    val failure = result.error
    if (failure != null && failure !is IssuesFound) throw AssertionError(output.toString(), failure)
    val issues = checkNotNull(result.container) { output.toString() }.issues
    return DetektRun(issues, output.toString())
}
