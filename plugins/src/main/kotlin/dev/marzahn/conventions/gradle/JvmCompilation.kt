package dev.marzahn.conventions.gradle

import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinCommonCompilerOptions
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmCompilerOptions

internal fun KotlinCommonCompilerOptions.failOnWarnings() {
    allWarningsAsErrors.set(true)
}

internal fun KotlinJvmCompilerOptions.compileAgainstJdkOfJvmTarget() {
    freeCompilerArgs.addAll(jvmTarget.map { listOf("-Xjdk-release=${it.target}") })
}

internal fun Project.compileJavaFor(jvmTarget: Provider<JvmTarget>) {
    tasks.withType<JavaCompile>().configureEach {
        options.release.set(jvmTarget.map { JavaVersion.toVersion(it.target).majorVersion.toInt() })
    }
}
