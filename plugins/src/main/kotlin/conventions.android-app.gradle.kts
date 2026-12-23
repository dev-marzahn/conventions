import dev.marzahn.conventions.gradle.configureReleaseSigning
import dev.marzahn.conventions.gradle.failOnWarnings
import dev.marzahn.conventions.gradle.useSharedLevels
import dev.marzahn.conventions.gradle.useSharedVersion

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

useSharedVersion(android)
configureReleaseSigning(android)

kotlin {
    compilerOptions {
        failOnWarnings()
    }
}
