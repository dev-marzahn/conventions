import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
    id("licensed-publishing")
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
    implementation("dev.detekt:detekt-gradle-plugin:${libs.versions.detekt.get()}")
    implementation("net.sourceforge.pmd:pmd-kotlin:7.30.0") {
        exclude(group = "nl.stokpop.typemapper")
    }
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.snakeyaml.engine)
}

abstract class WritePublishedCoordinates : DefaultTask() {
    @get:Input
    abstract val artifactGroup: Property<String>

    @get:Input
    abstract val artifactVersion: Property<String>

    @get:Input
    abstract val junitVersion: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun write() {
        val packageDirectory = outputDirectory.get().dir("dev/marzahn/conventions/gradle").asFile
        packageDirectory.mkdirs()
        packageDirectory.resolve("PublishedCoordinates.kt").writeText(
            """
            |package dev.marzahn.conventions.gradle
            |
            |internal const val CONVENTIONS_GROUP = "${artifactGroup.get()}"
            |internal const val CONVENTIONS_VERSION = "${artifactVersion.get()}"
            |internal const val JUNIT_VERSION = "${junitVersion.get()}"
            |
            """.trimMargin(),
        )
    }
}

val writePublishedCoordinates = tasks.register<WritePublishedCoordinates>("writePublishedCoordinates") {
    artifactGroup.set(project.group.toString())
    artifactVersion.set(project.version.toString())
    junitVersion.set(conventions.versions.junit)
    outputDirectory.set(layout.buildDirectory.dir("generated/publishedCoordinates"))
}

kotlin.sourceSets.main {
    kotlin.srcDir(writePublishedCoordinates)
}

val androidSdk: Provider<String> = providers.environmentVariable("ANDROID_HOME").orElse(
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.map { text ->
        Properties().apply { load(text.reader()) }.getProperty("sdk.dir")
    },
)

tasks.test {
    description = "Builds sample consumers that apply each plugin as published to Maven local."
    dependsOn(tasks.publishToMavenLocal, ":rules:publishToMavenLocal", ":testing:publishToMavenLocal", ":catalog:publishToMavenLocal")
    systemProperty("conventions.version", project.version.toString())
    val sdk = androidSdk
    doFirst {
        val sdkDir = sdk.orNull ?: error("Set ANDROID_HOME, or sdk.dir in local.properties, to build the Android samples.")
        environment("ANDROID_HOME", sdkDir)
    }
}
