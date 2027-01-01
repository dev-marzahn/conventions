package dev.marzahn.conventions.toolchain.version

import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction

@TaskAction(executionAvoidance = ExecutionAvoidance.Disabled)
fun generateAppVersion(generateCode: Boolean, @Output sourceDirectory: Path) {
    val sourceFile = sourceDirectory.resolve("dev/marzahn/conventions/version/AppVersion.kt")
    if (generateCode) {
        sourceFile.writeIfChanged(sourceOf(AppVersion.ofBuild()))
    } else {
        sourceFile.deleteIfExists()
    }
}

private fun sourceOf(version: AppVersion): String = """
    package dev.marzahn.conventions.version

    public object AppVersion {
        public const val NAME: String = "${version.name}"
    }

""".trimIndent()

private fun Path.writeIfChanged(text: String) {
    if (exists() && readText() == text) return
    createParentDirectories()
    writeText(text)
}
