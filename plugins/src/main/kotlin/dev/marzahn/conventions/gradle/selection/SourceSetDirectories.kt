package dev.marzahn.conventions.gradle.selection

import com.android.build.api.dsl.CommonExtension
import java.io.File
import org.gradle.api.Project
import org.gradle.kotlin.dsl.findByType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension

private const val KMP_DEVICE_TESTS = "androidDeviceTest"
private const val ANDROID_DEVICE_TESTS = "androidTest"

private val TEST_SOURCE_SET = Regex("""test(?:[A-Z]\w*)?|\w*Test|androidTest[A-Z]\w*""")

internal class SourceSetDirectories(
    sourceSet: String,
    val holdsDeviceTests: Boolean,
    val kotlinDirectories: List<File>,
    javaOnlyDirectories: List<File> = emptyList(),
) {
    val holdsTests: Boolean = holdsTestsByName(sourceSet)
    val directories: List<File> = kotlinDirectories + javaOnlyDirectories
}

internal fun holdsTestsByName(sourceSet: String): Boolean = TEST_SOURCE_SET.matches(sourceSet)

internal fun Project.sourceSetDirectories(): List<SourceSetDirectories> =
    kotlinSourceSetDirectories() + androidSourceSetDirectories()

private fun Project.kotlinSourceSetDirectories(): List<SourceSetDirectories> {
    val kotlin = extensions.findByType<KotlinProjectExtension>() ?: return emptyList()
    return kotlin.sourceSets.map { sourceSet ->
        val kotlinDirectories = sourceSet.kotlin.srcDirs.toList()
        SourceSetDirectories(
            sourceSet = sourceSet.name,
            holdsDeviceTests = kotlin is KotlinMultiplatformExtension && sourceSet.name == KMP_DEVICE_TESTS,
            kotlinDirectories = kotlinDirectories,
            javaOnlyDirectories = kotlinDirectories.map { it.javaDirectoryBesideIt() },
        )
    }
}

private fun File.javaDirectoryBesideIt(): File = resolveSibling("java")

private fun Project.androidSourceSetDirectories(): List<SourceSetDirectories> {
    val android = extensions.findByType<CommonExtension>() ?: return emptyList()
    return android.sourceSets.map { sourceSet ->
        SourceSetDirectories(
            sourceSet = sourceSet.name,
            holdsDeviceTests = sourceSet.name == ANDROID_DEVICE_TESTS,
            kotlinDirectories = (sourceSet.kotlin.directories + sourceSet.java.directories).map(::file),
        )
    }
}
