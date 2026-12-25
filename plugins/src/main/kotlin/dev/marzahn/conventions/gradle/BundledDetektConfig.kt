package dev.marzahn.conventions.gradle

import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register

internal val Project.conventionsDetektDirectory: Provider<Directory>
    get() = layout.buildDirectory.dir("conventions/detekt")

internal fun Project.registerSharedDetektConfig(): TaskProvider<WriteTextFile> =
    tasks.register<WriteTextFile>("writeSharedDetektConfig") {
        description = "Writes the shared detekt config bundled with the convention plugins."
        text.set(bundledDetektConfig("detekt.yml"))
        file.set(conventionsDetektDirectory.map { it.file("shared.yml") })
    }

internal fun Project.registerWalkDetektConfig(): TaskProvider<WriteTextFile> =
    tasks.register<WriteTextFile>("writeWalkDetektConfig") {
        description = "Writes the detekt config that treats a walk's main sources as test sources."
        text.set(bundledDetektConfig("walk-detekt.yml"))
        file.set(conventionsDetektDirectory.map { it.file("walk.yml") })
    }

internal fun Project.registerChangedOnlyDetektConfig(): TaskProvider<WriteTextFile> =
    tasks.register<WriteTextFile>("writeChangedOnlyDetektConfig") {
        description = "Writes the detekt config that turns off the rules that need the whole module."
        text.set(bundledDetektConfig("changed-only-detekt.yml"))
        file.set(conventionsDetektDirectory.map { it.file("changed-only.yml") })
    }

private fun bundledDetektConfig(name: String): String =
    requireNotNull(WriteTextFile::class.java.getResource(name)) {
        "The detekt config $name is missing from the plugins artifact."
    }.readText()
