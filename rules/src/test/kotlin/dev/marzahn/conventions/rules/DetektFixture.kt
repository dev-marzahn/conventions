package dev.marzahn.conventions.rules

import dev.detekt.tooling.api.DetektCli
import dev.detekt.tooling.api.IssuesFound
import java.io.File

internal fun detektFindings(input: File, config: File, vararg libraries: Class<*>) = run {
    val args = mutableListOf("--input", input.path, "--config", config.path, "--disable-default-rulesets", "--debug")
    if (libraries.isNotEmpty()) {
        val classpath = (libraries.toList() + Unit::class.java).joinToString(File.pathSeparator) {
            File(it.protectionDomain.codeSource.location.toURI()).path
        }
        args += listOf("--analysis-mode", "full", "--classpath", classpath)
    }
    val output = StringBuilder()
    val result = DetektCli.load().run(args.toTypedArray(), output, output)
    val failure = result.error
    if (failure != null && failure !is IssuesFound) throw AssertionError(output.toString(), failure)
    check("compiler error" !in output) { output.toString() }
    checkNotNull(result.container) { output.toString() }.issues
}
