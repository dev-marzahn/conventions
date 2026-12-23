package dev.marzahn.conventions.gradle.selection

import com.android.build.api.dsl.CommonExtension
import java.io.File
import org.gradle.api.Project
import org.gradle.kotlin.dsl.findByType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension

private const val KMP_DEVICE_TESTS = "androidDeviceTest"
private const val ANDROID_DEVICE_TESTS = "androidTest"

internal class SourceSetDirectories(val holdsDeviceTests: Boolean, val directories: List<File>)

internal fun Project.sourceSetDirectories(): List<SourceSetDirectories> =
    kotlinSourceSetDirectories() + androidSourceSetDirectories()

private fun Project.kotlinSourceSetDirectories(): List<SourceSetDirectories> {
    val kotlin = extensions.findByType<KotlinProjectExtension>() ?: return emptyList()
    return kotlin.sourceSets.map { sourceSet ->
        SourceSetDirectories(
            holdsDeviceTests = kotlin is KotlinMultiplatformExtension && sourceSet.name == KMP_DEVICE_TESTS,
            directories = sourceSet.kotlin.srcDirs.flatMap { listOf(it, it.javaDirectoryBesideIt()) },
        )
    }
}

private fun File.javaDirectoryBesideIt(): File = resolveSibling("java")

private fun Project.androidSourceSetDirectories(): List<SourceSetDirectories> {
    val android = extensions.findByType<CommonExtension>() ?: return emptyList()
    return android.sourceSets.map { sourceSet ->
        SourceSetDirectories(
            holdsDeviceTests = sourceSet.name == ANDROID_DEVICE_TESTS,
            directories = (sourceSet.kotlin.directories + sourceSet.java.directories).map(::file),
        )
    }
}
