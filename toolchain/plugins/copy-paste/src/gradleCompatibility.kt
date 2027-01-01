package dev.marzahn.conventions.toolchain.copypaste

import java.io.File
import java.nio.file.Path
import kotlin.io.path.name
import org.jetbrains.amper.plugins.PlatformSources

private val SOURCE_FOLDER = Regex("^src(?:@[^/]+|/(?:main|\\w+Main|debug|release|smoke)/(?:kotlin|java))?/")

private const val FOLDER_OF_EVERY_ANDROID_APP = "src@debug"

fun withoutSourceFolders(key: String): String {
    val paths = key.substringAfter(' ').substringAfter(' ')
    val pathsInFolders = paths.split(", ").map { it.replace(SOURCE_FOLDER, "") }
    return key.removeSuffix(paths) + pathsInFolders.sorted().joinToString()
}

fun PlatformSources.kotlinFiles(): List<File> = directories.flatMap(Path::kotlinFiles).sorted()

fun PlatformSources.kotlinFilesInOrderOfGradleFolders(): List<File> {
    val isAndroidApp = directories.any { it.name == FOLDER_OF_EVERY_ANDROID_APP }
    val (sharedCode, suffix) = if (isAndroidApp) "main" to "" else "common" to "Main"
    fun sourceSetOf(directory: Path) = directory.name.substringAfter('@', missingDelimiterValue = sharedCode) + suffix
    return directories.sortedBy(::sourceSetOf).flatMap(Path::kotlinFiles)
}

private val PlatformSources.directories: List<Path> get() = sources.flatMap { it.sourceDirectories }.distinct()

private fun Path.kotlinFiles(): List<File> =
    toFile().walk().filter { it.isFile && it.extension == "kt" }.sorted().toList()
