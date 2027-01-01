package dev.marzahn.conventions.toolchain.imports

import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.PlatformSources
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.readLines
import kotlin.io.path.walk

@TaskAction
fun checkWildcardImports(@Input sources: PlatformSources) {
    val findings = sources.sources
        .flatMap { it.sourceDirectories }
        .distinct()
        .filter { it.exists() }
        .flatMap { directory -> directory.walk().filter { it.extension == "kt" } }
        .flatMap(::wildcardImportsIn)
    check(findings.isEmpty()) { findings.joinToString("\n") }
}

private fun wildcardImportsIn(file: Path): List<String> = file.readLines().mapIndexedNotNull { index, line ->
    "$file:${index + 1}: imports a whole package".takeIf { line.startsWith("import ") && line.endsWith(".*") }
}
