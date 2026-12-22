import dev.marzahn.conventions.gradle.configureReleaseSigning
import dev.marzahn.conventions.gradle.failOnWarnings
import dev.marzahn.conventions.gradle.useSharedLevels

plugins {
    id("com.android.application")
    id("conventions.detekt")
    id("conventions.test-tiers")
    id("conventions.android-lint")
}

android {
    useSharedLevels()

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

configureReleaseSigning(android)

kotlin {
    compilerOptions {
        failOnWarnings()
    }
}
