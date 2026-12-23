import dev.marzahn.conventions.gradle.SHARED_JVM_TARGET
import dev.marzahn.conventions.gradle.SHARED_MIN_SDK
import dev.marzahn.conventions.gradle.compileAgainstJdkOfJvmTarget
import dev.marzahn.conventions.gradle.compileCommonCodeIncrementallyByDefault
import dev.marzahn.conventions.gradle.failOnWarnings
import dev.marzahn.conventions.gradle.sharedCompileSdk
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("conventions.detekt")
    id("conventions.test-tiers")
    id("conventions.android-lint")
}

compileCommonCodeIncrementallyByDefault()

kotlin {
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("jvmShared") {
                withJvm()
                withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    jvm {
        compilerOptions {
            jvmTarget = SHARED_JVM_TARGET
            compileAgainstJdkOfJvmTarget()
        }
    }

    android {
        compileSdk { sharedCompileSdk() }
        minSdk = SHARED_MIN_SDK
        compilerOptions {
            jvmTarget = SHARED_JVM_TARGET
        }
    }

    compilerOptions {
        failOnWarnings()
    }
}
