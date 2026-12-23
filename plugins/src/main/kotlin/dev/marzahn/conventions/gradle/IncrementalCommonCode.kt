package dev.marzahn.conventions.gradle

import java.util.Properties
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.extra

private const val INCREMENTAL_COMMON_CODE = "kotlin.jvm.enableIncrementalCompilationOfCommonSources"

internal fun Project.compileCommonCodeIncrementallyByDefault() {
    extra[INCREMENTAL_COMMON_CODE] =
        findProperty(INCREMENTAL_COMMON_CODE) ?: localProperty(INCREMENTAL_COMMON_CODE).getOrElse("true")
}

private fun Project.localProperty(name: String): Provider<String> =
    providers.fileContents(isolated.rootProject.projectDirectory.file("local.properties")).asText.map { text ->
        Properties().apply { load(text.reader()) }.getProperty(name)
    }
