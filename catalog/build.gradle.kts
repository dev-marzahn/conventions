import dev.marzahn.conventions.buildlogic.passAndroidSdk
import dev.marzahn.conventions.buildlogic.skipUntilInputsChange

plugins {
    base
    `version-catalog`
    id("licensed-publishing")
}

val gradleVersion = rootProject.file("gradle-version.txt").readText().trim()
val detektPlugin = libs.plugins.detekt.get()

catalog {
    versionCatalog {
        from(files("conventions.versions.toml"))
        version("gradle", gradleVersion)
        version("detekt", detektPlugin.version.requiredVersion)
        plugin("detekt", detektPlugin.pluginId).versionRef("detekt")
    }
}

publishing {
    publications {
        create<MavenPublication>("catalog") {
            from(components["versionCatalog"])
        }
    }
}

val checkoutRepository = publishing.repositories.named<MavenArtifactRepository>("checkout").get().url

val resolvePublishedCatalog = tasks.register<Exec>("resolvePublishedCatalog") {
    description = "Imports the catalog published to the repository of this checkout into an empty project, " +
        "resolves every alias and checks the JUnit Platform version and the Gradle version its wrapper reads."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    dependsOn("publishAllPublicationsToCheckoutRepository")
    inputs.files(
        fileTree("consumer") { exclude("build", ".gradle", ".kotlin") },
        fileTree(checkoutRepository) { include("**/catalog/${project.version}/**") },
        rootProject.file("gradle/wrapper/gradle-wrapper.properties"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("gradleVersion", gradleVersion)
    workingDir = file("consumer")
    commandLine(
        rootProject.file("gradlew"),
        "-PconventionsRepository=$checkoutRepository",
        "-PconventionsVersion=${project.version}",
        "-PexpectedGradleVersion=$gradleVersion",
        "resolveCatalog",
        "checkJunitPlatformVersion",
        "checkWrapperVersion",
    )
    skipUntilInputsChange()
}

val testToolchainConsumer = tasks.register<Exec>("testToolchainConsumer") {
    description = "Builds a project on the Kotlin Toolchain fork with the catalog of this checkout, and checks that " +
        "the build refuses a changed one."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    val generatedCatalog = tasks.generateCatalogAsToml.get()
    val libraryAliases = versionCatalogs.named("conventions").libraryAliases.joinToString(",")
    val testFile = "toolchain-consumer.test.mjs"
    inputs.files(
        generatedCatalog,
        testFile,
        fileTree("toolchain-consumer") { exclude("build") },
        rootProject.file("keys/conventions-release.asc"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("libraryAliases", libraryAliases)
    environment("CATALOG_FILE", generatedCatalog.outputFile.get().asFile.path)
    environment("CATALOG_LIBRARIES", libraryAliases)
    environment("WORK_DIRECTORY", layout.buildDirectory.dir("toolchain-consumer").get().asFile.path)
    passAndroidSdk()
    commandLine("node", "--test", testFile)
    skipUntilInputsChange()
}

tasks.check {
    dependsOn(resolvePublishedCatalog, testToolchainConsumer)
}
