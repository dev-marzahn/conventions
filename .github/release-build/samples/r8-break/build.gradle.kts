plugins {
    id("conventions.android-app")
}

android {
    namespace = "dev.marzahn.conventions.releasebuild"

    buildTypes {
        release {
            proguardFiles("keep-sample.pro")
        }
    }
}

dependencies {
    implementation(conventions.kotlinx.coroutines.swing)
}
