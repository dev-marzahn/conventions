package dev.marzahn.conventions.buildlogic

import java.util.Properties
import org.gradle.api.Project
import org.gradle.api.provider.Provider

fun Project.androidSdk(): Provider<String> = providers.environmentVariable("ANDROID_HOME").orElse(
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.map { text ->
        Properties().apply { load(text.reader()) }.getProperty("sdk.dir")
    },
)
