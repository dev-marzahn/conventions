package dev.marzahn.conventions.testing.toolchain

import dev.marzahn.conventions.testing.impact.ClassGraph
import dev.marzahn.conventions.testing.impact.ConstantUses
import dev.marzahn.conventions.testing.impact.ModuleClassFiles
import dev.marzahn.conventions.testing.impact.ModuleSource
import dev.marzahn.conventions.testing.impact.SourceFile
import dev.marzahn.conventions.testing.impact.TestImpact
import dev.marzahn.conventions.testing.selection.BuildLayout
import dev.marzahn.conventions.testing.selection.BuildTool
import dev.marzahn.conventions.testing.selection.ChangeReach
import dev.marzahn.conventions.testing.selection.Reach
import dev.marzahn.conventions.testing.selection.SourceIndex
import java.io.File

private const val PLUGIN_FILE = "plugin.yaml"
private const val COPY_PASTE_BASELINE = "config/cpd/baseline.txt"
private const val COMPILED_CLASSES = "artifacts/CompiledJvmArtifact"

internal class KotlinToolchainBuild(moduleDirectory: File, classPath: List<File>) {
    private val module = moduleDirectory.name
    private val project = ToolchainProject.holding(moduleDirectory)
    private val ownTestClasses = classPath.filter { it.holdsTestClassesOf(module) }
    private val buildDirectory = File(
        ownTestClasses.firstOrNull()?.invariantSeparatorsPath?.substringBeforeLast("/$COMPILED_CLASSES/")
            ?: error("The class path holds no compiled tests of the module $module, so nothing tells what they reach."),
    )
    private val directoryByModule = project.moduleDirectories.groupBy { it.name }
        .mapValues { (name, directories) ->
            directories.singleOrNull() ?: error("These modules are all named $name: ${directories.joinToString()}.")
        }
    private val sourceByPath = project.moduleDirectories
        .flatMapTo(mutableSetOf()) { it.walkTopDown().onEnter(::mayHoldSources) }
        .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
        .associate { pathFromRoot(it) to SourceFile.read(it) }
    private val layout = BuildLayout(
        buildTool = BuildTool.KOTLIN_TOOLCHAIN,
        directoryByModule = directoryByModule.mapValues { (_, directory) -> pathFromRoot(directory) },
        includedBuildDirectories = project.moduleDirectories.filter { it.resolve(PLUGIN_FILE).isFile }
            .mapTo(mutableSetOf(), ::pathFromRoot),
        deviceTestDirectories = emptySet(),
        otherSourceDirectories = emptySet(),
        copyPasteBaselines = directoryByModule.values.mapTo(mutableSetOf()) {
            pathFromRoot(it.resolve(COPY_PASTE_BASELINE))
        },
    )
    val testImpact = TestImpact.of(
        testClasses = ModuleClassFiles.read(module, ownTestClasses),
        mainClasses = (classPath - ownTestClasses.toSet()).mapNotNull { entry ->
            moduleThatBuilt(entry)?.let { ModuleClassFiles.read(it, listOf(entry)) }
        },
        constantUses = ConstantUses.of(sourceByPath.values + generatedSources()),
    )

    fun reachesOf(changedPaths: List<String>): Set<Reach> = ChangeReach(
        build = layout,
        sources = SourceIndex.of(sourceByPath),
        compiledSources = testImpact.sourceFiles +
            changedPaths.mapNotNullTo(mutableSetOf(), layout::moduleOf).flatMap(::sourcesCompiledIn),
    ).of(changedPaths)

    private fun sourcesCompiledIn(module: String): Set<ModuleSource> {
        val classes = buildDirectory.resolve(COMPILED_CLASSES).listFiles().orEmpty()
            .filter { moduleThatBuilt(it) == module }
        return ClassGraph(listOf(ModuleClassFiles.read(module, classes)), ConstantUses.of(emptyList())).sourceFiles
    }

    private fun moduleThatBuilt(output: File): String? =
        directoryByModule.keys.filter(output::holdsClassesOf).maxByOrNull { it.length }

    private fun generatedSources(): List<SourceFile> =
        buildDirectory.resolve("generated").walkTopDown().filter { it.extension == "kt" }.map(SourceFile::read).toList()

    private fun mayHoldSources(directory: File): Boolean =
        directory in project.moduleDirectories || !(directory.name.startsWith(".") || directory == buildDirectory)

    private fun pathFromRoot(file: File): String = file.relativeTo(project.root).invariantSeparatorsPath
}

private fun File.holdsClassesOf(module: String): Boolean {
    val name = Regex.escape(module)
    val jar = "tasks/_${name}_jar(?:Jvm|Android)[^/]*/[^/]+"
    val directory = "$COMPILED_CLASSES/$name(?:jvm|android)[^/]*(?:/[^/]+)?"
    return Regex(".*/(?:$jar|$directory)").matches(invariantSeparatorsPath)
}

private fun File.holdsTestClassesOf(module: String): Boolean =
    Regex(".*/$COMPILED_CLASSES/${Regex.escape(module)}(?:jvm|android)Test[^/]*/[^/]+").matches(invariantSeparatorsPath)
