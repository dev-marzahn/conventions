import dev.marzahn.conventions.gradle.SHARED_COMPILE_SDK
import dev.marzahn.conventions.gradle.SHARED_JAVA_VERSION
import dev.marzahn.conventions.gradle.SHARED_MIN_SDK
import dev.marzahn.conventions.gradle.SHARED_TARGET_SDK
import dev.marzahn.conventions.gradle.configureReleaseSigning
import dev.marzahn.conventions.gradle.failOnWarnings

plugins {
    id("com.android.application")
    id("conventions.detekt")
    id("conventions.test-tiers")
    id("conventions.android-lint")
}

android {
    compileSdk = SHARED_COMPILE_SDK

    defaultConfig {
        minSdk = SHARED_MIN_SDK
        targetSdk = SHARED_TARGET_SDK
    }

    compileOptions {
        sourceCompatibility = SHARED_JAVA_VERSION
        targetCompatibility = SHARED_JAVA_VERSION
    }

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
