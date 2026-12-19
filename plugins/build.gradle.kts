import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
    `maven-publish`
    alias(libs.plugins.detekt)
}

java {
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:${conventions.versions.kotlin.get()}")
    implementation("com.android.tools.build:gradle:${conventions.versions.agp.get()}")
    testImplementation(kotlin("test-junit"))
}

val androidSdk: Provider<String> = providers.environmentVariable("ANDROID_HOME").orElse(
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.map { text ->
        Properties().apply { load(text.reader()) }.getProperty("sdk.dir")
    },
)

tasks.test {
    description = "Builds sample consumers that apply each plugin as published to Maven local."
    dependsOn(tasks.publishToMavenLocal)
    systemProperty("conventions.version", project.version.toString())
    val sdk = androidSdk
    doFirst {
        val sdkDir = sdk.orNull ?: error("Set ANDROID_HOME, or sdk.dir in local.properties, to build the Android samples.")
        environment("ANDROID_HOME", sdkDir)
    }
}
