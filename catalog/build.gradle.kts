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

val resolveFromMavenLocal = tasks.register<Exec>("resolveFromMavenLocal") {
    description = "Imports the catalog published to Maven local into an empty project, resolves every alias " +
        "and checks the Gradle version its wrapper reads."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    dependsOn(tasks.publishToMavenLocal)
    inputs.property("gradleVersion", gradleVersion)
    workingDir = file("consumer")
    commandLine(
        rootProject.file("gradlew"),
        "-PconventionsVersion=${project.version}",
        "-PexpectedGradleVersion=$gradleVersion",
        "resolveCatalog",
        "checkWrapperVersion",
    )
}

tasks.check {
    dependsOn(resolveFromMavenLocal)
}
