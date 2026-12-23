plugins {
    id("conventions.android-app")
}

android {
    namespace = "dev.marzahn.conventions.releasebuild"

    buildTypes {
        release {
            signingConfig = null
        }
    }
}
