package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.CompileSdkSpec
import org.gradle.api.JavaVersion
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

private const val SHARED_JVM_LEVEL = 17

internal val SHARED_JVM_TARGET: JvmTarget = JvmTarget.fromTarget(SHARED_JVM_LEVEL.toString())
internal val SHARED_JAVA_VERSION: JavaVersion = JavaVersion.toVersion(SHARED_JVM_LEVEL)

private const val SHARED_COMPILE_SDK = 37
private const val SHARED_COMPILE_SDK_MINOR = 1

internal fun CompileSdkSpec.sharedCompileSdk() {
    version = release(SHARED_COMPILE_SDK) { minorApiLevel = SHARED_COMPILE_SDK_MINOR }
}

internal const val SHARED_MIN_SDK = 26
internal const val SHARED_TARGET_SDK = 37
