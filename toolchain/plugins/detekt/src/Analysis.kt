package dev.marzahn.conventions.toolchain.detekt

import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.walk
import org.jetbrains.amper.plugins.CompilationSources
import org.jetbrains.amper.plugins.CompilationType
import org.jetbrains.amper.plugins.Platform

private const val CHECKED_VARIANT = "debug"
private val typedPlatforms = setOf(Platform.Jvm, Platform.Android)

internal class Analysis(
    val names: List<String>,
    val platform: Platform,
    val isTest: Boolean,
    val folders: List<Path>,
    val libraries: List<Path>,
    private val ownClasses: OwnClasses,
    private val scope: Scope,
) {
    val name: String get() = names.first()
    val files: List<Path> = scope.filesAmong(folders.flatMap(Path::kotlinFiles))

    fun classesToRead(workFolder: Path): ClassesToRead = scope.classesOf(ownClasses, workFolder)
}

private class CodeOfAnalysis(val names: List<String>, val folders: List<Path>, val ownClasses: OwnClasses)

internal fun ModuleCode.analyses(scope: Scope): List<Analysis> {
    val holdsOnlyTests = ModuleFile(moduleFile).holdsOnlyTests
    return sources.sources
        .filter { it.platform in typedPlatforms }
        .flatMap { source ->
            codePerAnalysis(source).map {
                Analysis(
                    names = it.names,
                    platform = source.platform,
                    isTest = holdsOnlyTests || source.compilation == CompilationType.Test,
                    folders = it.folders,
                    libraries = classpath(source.platform, source.compilation),
                    ownClasses = it.ownClasses,
                    scope = scope,
                )
            }
        }
        .filter { it.files.isNotEmpty() }
}

internal val ModuleCode.isMultiplatform: Boolean get() = sources.sources.distinctBy { it.platform }.size > 1

private fun ModuleCode.codePerAnalysis(source: CompilationSources): List<CodeOfAnalysis> {
    val isTest = source.compilation == CompilationType.Test
    if (hasVariants() && !isTest) return codePerVariant(source)
    val isOnlyTarget = sources.sources.map { it.platform }.toSet().intersect(typedPlatforms).size == 1
    val compilation = when {
        !isTest -> "main"
        source.platform == Platform.Android -> "hostTest"
        else -> "test"
    }
    val names = when {
        hasVariants() -> listOf("${CHECKED_VARIANT}UnitTest")
        isOnlyTarget -> listOf(compilation)
        else -> listOf("$compilation${source.platform}", compilation)
    }
    val compiled = compiledClasses(source.platform)
    val ownClasses = if (isTest) ClassesOfTests(moduleName, compiled, compiledTests(source.platform)) else OwnClasses { compiled }
    return listOf(CodeOfAnalysis(names, source.sourceDirectories, ownClasses))
}

private fun ModuleCode.hasVariants(): Boolean =
    sources.sources.any { source -> source.sourceDirectories.any { it.variant == CHECKED_VARIANT } }

private val Path.variant: String? get() = name.substringAfter('@', missingDelimiterValue = "").ifEmpty { null }

private fun ModuleCode.codePerVariant(source: CompilationSources): List<CodeOfAnalysis> {
    val (foldersOfAll, variantFolders) = source.sourceDirectories.partition { it.variant == null }
    val checkedFolder = variantFolders.single { it.variant == CHECKED_VARIANT }
    val compiled = compiledClasses(source.platform)
    val checked = CodeOfAnalysis(listOf(CHECKED_VARIANT), foldersOfAll.plusElement(checkedFolder)) { compiled }
    val others = variantFolders.minusElement(checkedFolder).filter { it.kotlinFiles().isNotEmpty() }.map { folder ->
        CodeOfAnalysis(
            names = listOfNotNull(folder.variant),
            folders = foldersOfAll.plusElement(folder),
            ownClasses = ClassesOfOtherVariant(
                moduleName = moduleName,
                variantFolder = folder,
                checkedVariant = CompiledVariant(checkedFolder, sharedFolders = foldersOfAll, compiled),
                libraries = classpath(source.platform, source.compilation),
                jvmRelease = compiler.jvmRelease,
            ),
        )
    }
    return listOf(checked) + others
}

private fun ModuleCode.classpath(platform: Platform, compilation: CompilationType): List<Path> =
    classpaths.classpaths
        .filter { it.platform == platform && it.compilation == compilation }
        .flatMap { it.resolvedFiles }

private fun ModuleCode.compiledClasses(platform: Platform): List<Path> {
    val compiledInto = moduleName + if (platform == Platform.Android) "androiddebug" else "jvm"
    return classpath(platform, CompilationType.Test).filter { entry -> entry.any { it.name == compiledInto } }
}

private fun ModuleCode.compiledTests(platform: Platform): Path {
    val artifact = moduleName + if (platform == Platform.Android) "androidTestdebug" else "jvmTest"
    return Path(projectFolder) / "build/artifacts/CompiledJvmArtifact" / artifact
}

private fun Path.kotlinFiles(): List<Path> = filesEndingIn("kt", "kts")

internal fun Path.filesEndingIn(vararg extensions: String): List<Path> =
    if (exists()) walk().filter { it.extension in extensions }.sorted().toList() else emptyList()
