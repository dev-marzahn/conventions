package dev.marzahn.conventions.gradle

import java.io.File

internal fun androidBuildTool(executable: String): File {
    val sdkRoot = requireNotNull(System.getenv("ANDROID_HOME")) {
        "ANDROID_HOME is unset."
    }
    val buildTools = File(sdkRoot, "build-tools")
    val tool = buildTools.listFiles()
        ?.filter { it.isDirectory }
        ?.sortedByDescending { it.name }
        ?.map { File(it, executable) }
        ?.firstOrNull { it.isFile }
    return requireNotNull(tool) { "No $executable found under $buildTools" }
}
