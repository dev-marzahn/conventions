package dev.marzahn.conventions.gradle

import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import com.android.build.api.variant.AndroidComponentsExtension
import dev.detekt.gradle.Detekt
import java.io.File
import org.gradle.api.Project
import org.gradle.api.file.RegularFile
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

internal fun applicationDetektTask(componentName: String): String = "detekt${componentName.capitalized()}"

internal fun KotlinMultiplatformAndroidLibraryTarget.detektTaskOf(componentName: String): String {
    val compilation = compilations.single { it.componentName == componentName }
    return "detekt${compilation.name.capitalized()}${name.capitalized()}"
}

internal fun Project.checkApiLevels(
    androidComponents: AndroidComponentsExtension<*, *, *>,
    detektTaskOf: (componentName: String) -> String,
) {
    val bootClasspath = androidComponents.sdkComponents.bootClasspath
    androidComponents.onVariants { variant ->
        val variantTask = detektTaskOf(variant.name)
        val nestedTasks = variant.nestedComponents.map { detektTaskOf(it.name) }.toSet()
        val minSdk = variant.minSdk.apiLevel
        val apiLevelConfig = tasks.register<WriteDetektConfig>("write${variantTask.capitalized()}ApiLevelConfig") {
            description = "Writes the minSdk and API database the conventions.NewApi rule reads for $variantTask."
            text.set(bootClasspath.map { newApiConfig(minSdk, apiDatabaseOf(it)) })
            configFile.set(layout.buildDirectory.file("conventions/detekt/$variantTask-api-level.yml"))
        }
        tasks.withType<Detekt>().named { it == variantTask || it in nestedTasks }.configureEach {
            classpath.from(bootClasspath)
        }
        tasks.withType<Detekt>().named { it == variantTask }.configureEach {
            config.from(apiLevelConfig)
        }
    }
}

private fun apiDatabaseOf(bootClasspath: List<RegularFile>): File =
    bootClasspath.map { it.asFile }
        .single { it.name == "android.jar" }
        .resolveSibling("data/api-versions.xml")

private fun newApiConfig(minSdk: Int, apiDatabase: File): String =
    """
    |conventions:
    |  active: true
    |  NewApi:
    |    active: true
    |    minSdk: $minSdk
    |    apiDatabase: '${apiDatabase.path.replace("'", "''")}'
    |
    """.trimMargin()

private fun String.capitalized(): String = replaceFirstChar { it.uppercase() }
