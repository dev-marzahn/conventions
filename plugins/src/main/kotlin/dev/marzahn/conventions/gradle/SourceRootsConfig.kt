package dev.marzahn.conventions.gradle

import dev.marzahn.conventions.gradle.selection.SourceSetDirectories
import dev.marzahn.conventions.gradle.selection.holdsTestsByName
import dev.marzahn.conventions.gradle.selection.sourceSetDirectories
import java.io.File
import kotlin.io.path.invariantSeparatorsPathString
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register

private val TEST_FOLDERS_BY_NAME =
    listOf("**/src/test/**", "**/src/*Test/**", "**/src/androidTest*/**", "**/src/test[A-Z]*/**")

private val GLOB_SYNTAX = Regex("""[\\*?\[\]{}]""")

private fun everyFileIn(root: String): String = "./${root.replace(GLOB_SYNTAX) { "\\${it.value}" }}/**"

private fun String.folderUnderSrc(): String = "/$this".substringAfterLast("/src/", "").substringBefore('/')

internal fun List<String>.yamlList(): String = joinToString(", ", "[", "]") { it.yamlQuoted() }

internal fun Directory.pathsTo(directories: List<File>): List<String> {
    val base = asFile.toPath().toAbsolutePath().normalize()
    return directories
        .map { base.relativize(it.toPath().toAbsolutePath().normalize()).invariantSeparatorsPathString }
        .distinct()
        .sorted()
}

internal fun Project.registerSourceRootsConfig(basePath: DirectoryProperty): TaskProvider<WriteTextFile> =
    tasks.register<WriteTextFile>("writeSourceRootsConfig") {
        description = "Writes which source roots hold tests, for the detekt rules that treat tests apart."
        text.set(basePath.map { sourceRootsConfig(it) })
        file.set(conventionsDetektDirectory.map { it.file("source-roots.yml") })
    }

private fun Project.sourceRootsConfig(basePath: Directory): String {
    val buildRoot = layout.buildDirectory.get().asFile
    fun rootsOf(sourceSets: List<SourceSetDirectories>): List<String> =
        basePath.pathsTo(sourceSets.flatMap { it.kotlinDirectories }.filterNot { it.startsWith(buildRoot) })

    val sourceSets = sourceSetDirectories()
    val rootsWithMainCode = rootsOf(sourceSets.filterNot { it.holdsTests }).toSet()
    val (testRoots, mainRoots) = rootsOf(sourceSets).partition { root ->
        root !in rootsWithMainCode || holdsTestsByName(root.folderUnderSrc())
    }
    val packagesStartInSrc = mainRoots.any { it.substringAfterLast('/') == "src" }
    val testFoldersByName = if (packagesStartInSrc) emptyList() else TEST_FOLDERS_BY_NAME
    return """
        |style:
        |  ForbiddenMethodCall:
        |    excludes: ${(testFoldersByName + testRoots.map(::everyFileIn)).yamlList()}
        |conventions:
        |  mainSourceRoots: ${mainRoots.yamlList()}
        |  testSourceRoots: ${testRoots.yamlList()}
        |
        """.trimMargin()
}
