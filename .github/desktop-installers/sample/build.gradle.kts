import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(conventions.plugins.kotlin.jvm)
    alias(conventions.plugins.kotlin.compose)
    alias(conventions.plugins.compose.multiplatform)
}

dependencies {
    implementation(conventions.compose.foundation)
    implementation(conventions.compose.ui)
}

val builtCommit = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.map(String::trim)

compose.desktop {
    application {
        mainClass = "dev.marzahn.conventions.desktopinstallers.SampleKt"
        jvmArgs(
            "-Dsample.version=${providers.gradleProperty("conventionsVersion").get()}",
            "-Dsample.channel=${providers.gradleProperty("conventionsChannel").get()}",
            "-Dsample.commit=${builtCommit.get()}",
        )
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Sample"
            packageVersion = providers.gradleProperty("conventionsPackageVersion").get()
            modules("java.instrument")
        }
    }
}

val writeLibrarySource = tasks.register("writeLibrarySource") {
    val version = providers.gradleProperty("conventionsVersion")
    val librarySource = layout.buildDirectory.file("extra files/library source.txt")
    inputs.property("version", version)
    outputs.file(librarySource)
    doLast {
        librarySource.get().asFile.writeText("The library source for ${version.get()}")
    }
}

tasks.named { it in setOf("createReleaseDistributable", "packageReleaseMsi", "packageReleaseDeb") }.configureEach {
    dependsOn(writeLibrarySource)
}

val macosApp = layout.buildDirectory.dir("compose/binaries/main-release/app/Sample.app")

val verifySignature = tasks.register<Exec>("verifySignature") {
    dependsOn("createReleaseDistributable")
    commandLine("codesign", "--verify", "--deep", "--strict", macosApp.get().asFile.path)
}

tasks.register("createDistributableChangedAfterSigning") {
    dependsOn(verifySignature)
    val addedFile = macosApp.map { it.file("Contents/added-after-signing.txt") }
    doLast {
        addedFile.get().asFile.writeText("added after signing")
    }
}
