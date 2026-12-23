package dev.marzahn.conventions.gradle.selection

private val BUILD_FILE_SUFFIXES = listOf(".gradle.kts", ".gradle", ".versions.toml")
private val BUILD_FILE_NAMES = setOf("gradle.properties", "gradlew", "gradlew.bat")
private val BUILD_DIRECTORIES = setOf("gradle", "buildSrc")

internal class BuildLayout(
    private val directoryByModule: Map<String, String>,
    private val includedBuildDirectories: Set<String>,
) {
    fun configuresTheBuild(path: String): Boolean =
        BUILD_FILE_SUFFIXES.any(path::endsWith) ||
            path.substringAfterLast('/') in BUILD_FILE_NAMES ||
            (BUILD_DIRECTORIES + includedBuildDirectories).any { path.isIn(it) }

    fun moduleOf(path: String): String? =
        directoryByModule.entries
            .filter { (_, directory) -> path.isIn(directory) }
            .maxByOrNull { (_, directory) -> directory.length }
            ?.key

    private fun String.isIn(directory: String): Boolean =
        if (directory.isEmpty()) !startsWith("../") else startsWith("$directory/")
}
