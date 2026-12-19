package dev.marzahn.conventions.gradle

import org.gradle.api.JavaVersion
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

private const val SHARED_JVM_LEVEL = 17

internal val SHARED_JVM_TARGET: JvmTarget = JvmTarget.fromTarget(SHARED_JVM_LEVEL.toString())
internal val SHARED_JAVA_VERSION: JavaVersion = JavaVersion.toVersion(SHARED_JVM_LEVEL)

internal const val SHARED_COMPILE_SDK = 37
internal const val SHARED_MIN_SDK = 26
internal const val SHARED_TARGET_SDK = 37
