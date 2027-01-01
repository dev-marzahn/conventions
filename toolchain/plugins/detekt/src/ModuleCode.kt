package dev.marzahn.conventions.toolchain.detekt

import java.nio.file.Path
import org.jetbrains.amper.plugins.Classpath
import org.jetbrains.amper.plugins.Configurable
import org.jetbrains.amper.plugins.Dependency
import org.jetbrains.amper.plugins.PlatformClasspaths
import org.jetbrains.amper.plugins.PlatformSources

@Configurable
interface DetektSettings {
    val ruleSets: List<Dependency> get() = emptyList()
}

@Configurable
interface ModuleCode {
    val moduleName: String
    val moduleFolder: String
    val projectFolder: String
    val moduleFile: Path
    val sources: PlatformSources
    val classpaths: PlatformClasspaths
    val minSdk: String
    val compiler: CompilerSettings
    val ruleSets: Classpath
}

@Configurable
interface CompilerSettings {
    val jvmRelease: String?
    val languageVersion: String?
    val apiVersion: String?
    val explicitApi: String
    val progressiveMode: Boolean
    val optIns: List<String>?
    val freeCompilerArgs: List<String>?
}

internal fun CompilerSettings.detektArguments(): List<String> = listOfNotNull(
    jvmRelease?.let { listOf("--jvm-target", jvmTargetOf(it)) },
    languageVersion?.let { listOf("--language-version", it) },
    apiVersion?.let { listOf("--api-version", it) },
).flatten()

private fun jvmTargetOf(release: String): String = if (release.toInt() <= 8) "1.$release" else release

internal fun CompilerSettings.compilerArguments(isTest: Boolean): List<String> = buildList {
    optIns.orEmpty().forEach { addAll(listOf("-opt-in", it)) }
    if (progressiveMode) add("-progressive")
    if (explicitApi != "disable" && !isTest) add("-Xexplicit-api=$explicitApi")
    addAll(freeCompilerArgs.orEmpty())
}
