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

fun PlatformSources.kotlinFilesInGradleOrder(): List<File> {
    val directories = sources.flatMap { it.sourceDirectories }.distinct()
    val isAndroidApp = directories.any { it.name == FOLDER_OF_EVERY_ANDROID_APP }
    return directories
        .sortedBy { if (isAndroidApp) androidAppSourceSet(it) else multiplatformSourceSet(it) }
        .flatMap { directory -> directory.toFile().walk().filter { it.isFile && it.extension == "kt" }.sorted() }
}

private fun androidAppSourceSet(directory: Path): String = directory.qualifier ?: "main"

private fun multiplatformSourceSet(directory: Path): String = "${directory.qualifier ?: "common"}Main"

private val Path.qualifier: String?
    get() = name.substringAfter('@', missingDelimiterValue = "").ifEmpty { null }
