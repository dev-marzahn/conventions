package dev.marzahn.conventions.toolchain.features

import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction

@TaskAction(executionAvoidance = ExecutionAvoidance.Disabled)
fun generateFeatures(@Input flagsFile: Path, @Output sourceDirectory: Path) {
    sourceDirectory.resolve("dev/marzahn/conventions/features/Features.kt")
        .writeIfChanged(featuresSource(readFlags(flagsFile), Channel.ofBuild()))
}

private fun featuresSource(flags: List<FeatureFlag>, channel: Channel): String = buildString {
    appendLine("package dev.marzahn.conventions.features")
    appendLine()
    appendLine("public object Features {")
    flags.forEach { appendLine("    public const val ${it.name}: Boolean = ${it.isOnIn(channel)}") }
    appendLine("}")
}

private fun Path.writeIfChanged(text: String) {
    if (exists() && readText() == text) return
    createParentDirectories()
    writeText(text)
}
