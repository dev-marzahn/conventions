package dev.marzahn.conventions.gradle.selection

private val BUILD_FILE_SUFFIXES = listOf(".gradle.kts", ".gradle", ".versions.toml")
private val BUILD_FILE_NAMES = setOf("gradle.properties", "gradlew", "gradlew.bat")
private val BUILD_DIRECTORIES = setOf("gradle", "buildSrc")

internal class BuildLayout(
    private val directoryByModule: Map<String, String>,
    private val includedBuildDirectories: Set<String>,
    private val deviceTestDirectories: Set<String>,
    private val otherSourceDirectories: Set<String>,
    private val copyPasteBaselines: Set<String>,
) {
    fun configuresTheBuild(path: String): Boolean =
        !isCopyPasteBaseline(path) &&
            (
                BUILD_FILE_SUFFIXES.any(path::endsWith) ||
                    path.substringAfterLast('/') in BUILD_FILE_NAMES ||
                    path.isInAny(BUILD_DIRECTORIES + includedBuildDirectories)
            )

    fun isCopyPasteBaseline(path: String): Boolean = path in copyPasteBaselines

    fun isOnlyInDeviceTests(path: String): Boolean =
        path.isInAny(deviceTestDirectories) && !path.isInAny(otherSourceDirectories)

    fun moduleOf(path: String): String? =
        directoryByModule.entries
            .filter { (_, directory) -> path.isIn(directory) }
            .maxByOrNull { (_, directory) -> directory.length }
            ?.key

    private fun String.isInAny(directories: Set<String>): Boolean = directories.any { isIn(it) }

    private fun String.isIn(directory: String): Boolean =
        if (directory.isEmpty()) !startsWith("../") else startsWith("$directory/")
}
