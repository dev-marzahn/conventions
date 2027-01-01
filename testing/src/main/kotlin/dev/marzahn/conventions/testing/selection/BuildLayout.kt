package dev.marzahn.conventions.testing.selection

enum class BuildTool(
    val buildFileSuffixes: Set<String>,
    val buildFileNames: Set<String>,
    val buildDirectories: Set<String>,
) {
    GRADLE(
        buildFileSuffixes = setOf(".gradle.kts", ".gradle", ".versions.toml"),
        buildFileNames = setOf("gradle.properties", "gradlew", "gradlew.bat"),
        buildDirectories = setOf("gradle", "buildSrc"),
    ),
    KOTLIN_TOOLCHAIN(
        buildFileSuffixes = setOf(".module-template.yaml", ".versions.toml"),
        buildFileNames = setOf("project.yaml", "module.yaml", "plugin.yaml", "kotlin", "kotlin.bat"),
        buildDirectories = emptySet(),
    ),
}

class BuildLayout(
    private val buildTool: BuildTool,
    private val directoryByModule: Map<String, String>,
    private val includedBuildDirectories: Set<String>,
    private val deviceTestDirectories: Set<String>,
    private val otherSourceDirectories: Set<String>,
    private val copyPasteBaselines: Set<String>,
) {
    fun configuresTheBuild(path: String): Boolean =
        !isCopyPasteBaseline(path) &&
            (
                buildTool.buildFileSuffixes.any(path::endsWith) ||
                    path.substringAfterLast('/') in buildTool.buildFileNames ||
                    path.isInAny(buildTool.buildDirectories + includedBuildDirectories)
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
