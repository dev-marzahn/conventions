plugins {
    id("conventions.android-app")
}

android {
    namespace = "dev.marzahn.conventions.releasebuild"

    signingConfigs.named("release") {
        storePassword = providers.environmentVariable("RELEASE_STORE_PASSWORD").get()
    }
}
