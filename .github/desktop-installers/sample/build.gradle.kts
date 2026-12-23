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
        }
    }
}
