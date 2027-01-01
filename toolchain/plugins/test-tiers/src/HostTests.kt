package dev.marzahn.conventions.toolchain.tiers

import java.io.File

internal enum class HostPlatform(val option: String, val testArtifact: String) {
    JVM(option = "jvm", testArtifact = "jvmTest"),
    ANDROID(option = "android", testArtifact = "androidTestdebug"),
}

internal data class HostTests(val module: String, val platform: HostPlatform) {
    fun areBuiltIn(projectDirectory: File): Boolean =
        projectDirectory.resolve("build/artifacts/CompiledJvmArtifact/$module${platform.testArtifact}")
            .let { artifact -> listOf("kotlin-output", "java-output", "resources-output").map(artifact::resolve) }
            .any { !it.list().isNullOrEmpty() }
}

internal fun hostTestsInTable(modulesWithPlatforms: String): List<HostTests> {
    val rows = modulesWithPlatforms.lines()
        .filter { it.startsWith(COLUMN_BORDER) }
        .map { line -> line.trim(COLUMN_BORDER).split(COLUMN_BORDER).map(String::trim) }
    check(rows.size > 1 && rows.first() == listOf("Name", "Platforms")) {
        "`./kotlin show modules` no longer prints the table this command reads:\n$modulesWithPlatforms"
    }
    return rows.drop(1)
        .runningReduce { (moduleAbove), (module, platform) -> listOf(module.ifEmpty { moduleAbove }, platform) }
        .mapNotNull { (module, platform) ->
            HostPlatform.entries.find { it.name == platform }?.let { HostTests(module, it) }
        }
}

private const val COLUMN_BORDER = '│'
