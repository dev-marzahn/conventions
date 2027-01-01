import dev.marzahn.conventions.buildlogic.passAndroidSdk
import org.gradle.process.CommandLineArgumentProvider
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
    implementation(libs.pmd.kotlin) {
        exclude(group = "nl.stokpop.typemapper")
    }
    implementation("org.ow2.asm:asm-commons:9.11")
    implementation("org.tomlj:tomlj:2.2.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:${conventions.versions.kotlin.get()}")
    testImplementation("org.junit.jupiter:junit-jupiter-api:${conventions.versions.junit.get()}")
    testImplementation(libs.bcpg)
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

val sharedWithToolchain = rootProject.layout.projectDirectory.dir("toolchain/plugins/copy-paste/src/shared")

kotlin.sourceSets.main {
    kotlin.srcDir(writePublishedCoordinates)
    kotlin.srcDir(sharedWithToolchain)
}

detekt {
    source.from(sharedWithToolchain)
}

val checkoutRepository = file(publishing.repositories.named<MavenArtifactRepository>("checkout").get().url)

val testClassesPerSampleBuildDaemon = 5L
val sampleBuildDaemonMetaspace = "2560m"
val sampleBuildsCategory = "dev.marzahn.conventions.gradle.SampleBuilds"

tasks.test {
    description = "Runs the tests that build no sample consumer."
    useJUnit { excludeCategories(sampleBuildsCategory) }
}

tasks.register<Test>("sampleBuildTest") {
    description = "Builds sample consumers that apply each plugin as published to the repository of this checkout."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnit { includeCategories(sampleBuildsCategory) }
    forkEvery = testClassesPerSampleBuildDaemon
    systemProperty("conventions.sampleBuildDaemonMetaspace", sampleBuildDaemonMetaspace)
    dependsOn(
        listOf(":catalog", ":plugins", ":rules", ":testing").map { "$it:publishAllPublicationsToCheckoutRepository" },
    )
    inputs.files(fileTree(checkoutRepository) { include("**/${project.version}/**") })
        .withPropertyName("publishedArtifacts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    val repositoryPath = checkoutRepository.path
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dconventions.checkoutRepository=$repositoryPath") })
    passAndroidSdk()
}
