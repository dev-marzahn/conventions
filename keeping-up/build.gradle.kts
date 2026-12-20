plugins {
    base
}

val nodeTest = tasks.register<Exec>("nodeTest") {
    description = "Runs the drift check and Renovate preset tests."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    val scripts = fileTree(projectDir) { include("*.mjs") }
    inputs.files(
        scripts,
        rootProject.file("default.json"),
        rootProject.file(".github/dependabot.yml"),
        rootProject.file(".github/renovate.json"),
        rootProject.fileTree(".github") {
            include("workflows/*.yml", "workflows/*.yaml", "**/action.yml", "**/action.yaml")
        },
        rootProject.file("gradle-version.txt"),
        rootProject.file("gradle/libs.versions.toml"),
        rootProject.file("catalog/conventions.versions.toml"),
        rootProject.file("plugins/build.gradle.kts"),
        rootProject.file("rules/build.gradle.kts"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    val passed = layout.buildDirectory.file("node-test/passed")
    outputs.file(passed)
    val node = providers.exec {
        commandLine("node", "--version")
    }.standardOutput.asText
    doFirst {
        try {
            node.get()
        } catch (missing: GradleException) {
            throw GradleException("The keeping-up tests need Node.js on the PATH.", missing)
        }
    }
    commandLine("node", "check.mjs")
    doLast { passed.get().asFile.writeText("passed\n") }
}

tasks.check {
    dependsOn(nodeTest)
}
