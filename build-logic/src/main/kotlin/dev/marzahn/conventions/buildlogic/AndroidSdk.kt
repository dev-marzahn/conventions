package dev.marzahn.conventions.buildlogic

import java.util.Properties
import org.gradle.api.Task
import org.gradle.process.ProcessForkOptions

fun <T> T.passAndroidSdk() where T : Task, T : ProcessForkOptions {
    val providers = project.providers
    val localProperties = project.rootProject.layout.projectDirectory.file("local.properties")
    val androidSdk = providers.environmentVariable("ANDROID_HOME").orElse(
        providers.fileContents(localProperties).asText.map { text ->
            Properties().apply { load(text.reader()) }.getProperty("sdk.dir")
        },
    )
    doFirst {
        val sdkDir = androidSdk.orNull
            ?: error("Set ANDROID_HOME, or sdk.dir in local.properties, to build the Android samples.")
        environment("ANDROID_HOME", sdkDir)
    }
}
