package dev.marzahn.conventions.buildlogic

import java.util.Properties
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.provider.Provider
import org.gradle.process.ProcessForkOptions

fun Project.androidSdk(): Provider<String> = providers.environmentVariable("ANDROID_HOME").orElse(
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.map { text ->
        Properties().apply { load(text.reader()) }.getProperty("sdk.dir")
    },
)

fun <T> T.passAndroidSdk() where T : Task, T : ProcessForkOptions {
    val androidSdk = project.androidSdk()
    doFirst {
        val sdkDir = androidSdk.orNull
            ?: error("Set ANDROID_HOME, or sdk.dir in local.properties, to build the Android samples.")
        environment("ANDROID_HOME", sdkDir)
    }
}
