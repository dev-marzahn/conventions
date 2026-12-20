package dev.marzahn.conventions.rules

import dev.detekt.tooling.api.DetektCli
import dev.detekt.tooling.api.IssuesFound
import java.io.File
import org.junit.rules.TemporaryFolder

internal fun detektFindings(input: File, config: File, vararg libraries: Class<*>) =
    detekt(input, listOf("--config", config.path, "--disable-default-rulesets"), libraries)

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
    return detekt(root, args, libraries)
        .filter { it.ruleInstance.id in ruleIds }
        .groupBy { it.ruleInstance.id }
        .mapValues { (_, issues) ->
            issues.map { it.entity.location }
                .sortedWith(compareBy({ it.path }, { it.source.line }))
                .map { it.path.toFile().readLines()[it.source.line - 1].trim() }
        }
}

private fun detekt(input: File, configArgs: List<String>, libraries: Array<out Class<*>>) = run {
    val args = mutableListOf("--input", input.path, "--debug") + configArgs
    val classpathArgs = if (libraries.isEmpty()) emptyList() else {
        val classpath = (libraries.toList() + Unit::class.java).joinToString(File.pathSeparator) {
            File(it.protectionDomain.codeSource.location.toURI()).path
        }
        listOf("--analysis-mode", "full", "--classpath", classpath)
    }
    val output = StringBuilder()
    val result = DetektCli.load().run((args + classpathArgs).toTypedArray(), output, output)
    val failure = result.error
    if (failure != null && failure !is IssuesFound) throw AssertionError(output.toString(), failure)
    check("compiler error" !in output) { output.toString() }
    checkNotNull(result.container) { output.toString() }.issues
}
