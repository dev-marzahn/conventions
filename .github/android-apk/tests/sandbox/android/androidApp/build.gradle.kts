plugins {
    id("conventions.android-app")
}

val builtCommit = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.map(String::trim)

android {
    namespace = "dev.marzahn.conventions.sandbox"

    defaultConfig {
        manifestPlaceholders["commit"] = builtCommit.get()
        manifestPlaceholders["signingEnvironment"] = providers.environmentVariable("SIGNING_ENVIRONMENT").get()
    }
}
