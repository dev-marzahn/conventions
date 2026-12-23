plugins {
    id("conventions.android-app")
}

val builtCommit = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.map(String::trim)
val buildSecret = providers.environmentVariable("SAMPLE_BUILD_SECRET")

android {
    namespace = "dev.marzahn.conventions.androidapk"

    defaultConfig {
        manifestPlaceholders["channel"] = providers.gradleProperty("conventionsChannel").get()
        manifestPlaceholders["commit"] = builtCommit.get()
        manifestPlaceholders["secret"] = buildSecret.get()
    }
}

logger.lifecycle("The build secret is ${buildSecret.get()}")
logger.lifecycle("The key password is ${providers.environmentVariable("ANDROID_KEY_PASSWORD").get()}")
