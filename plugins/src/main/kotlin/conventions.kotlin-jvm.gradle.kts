import dev.marzahn.conventions.gradle.SHARED_JVM_TARGET
import dev.marzahn.conventions.gradle.compileAgainstJdkOfJvmTarget
import dev.marzahn.conventions.gradle.compileJavaFor
import dev.marzahn.conventions.gradle.failOnWarnings

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("conventions.detekt")
    id("conventions.test-tiers")
}

kotlin {
    compilerOptions {
        jvmTarget = SHARED_JVM_TARGET
        compileAgainstJdkOfJvmTarget()
        failOnWarnings()
    }
}

compileJavaFor(kotlin.compilerOptions.jvmTarget)
