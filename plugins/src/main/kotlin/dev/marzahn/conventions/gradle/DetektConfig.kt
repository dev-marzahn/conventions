package dev.marzahn.conventions.gradle

import dev.detekt.gradle.Detekt
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault

internal const val UNTYPED_DETEKT_TASK = "detekt"

@DisableCachingByDefault(because = "Writing a short text file is cheaper than fetching it from a cache.")
internal abstract class WriteDetektConfig : DefaultTask() {
    @get:Input
    abstract val text: Property<String>

    @get:OutputFile
    abstract val configFile: RegularFileProperty

    @TaskAction
    fun write() {
        configFile.get().asFile.writeText(text.get())
    }
}

private val sharedDetektConfigText: String =
    requireNotNull(WriteDetektConfig::class.java.getResource("detekt.yml")) {
        "The shared detekt config is missing from the plugins artifact."
    }.readText()

internal fun Project.registerSharedDetektConfig(): TaskProvider<WriteDetektConfig> =
    tasks.register<WriteDetektConfig>("writeSharedDetektConfig") {
        description = "Writes the shared detekt config bundled with the convention plugins."
        text.set(sharedDetektConfigText)
        configFile.set(layout.buildDirectory.file("conventions/detekt/shared.yml"))
    }

internal fun isTypedDetektTask(name: String): Boolean =
    name != UNTYPED_DETEKT_TASK && !name.endsWith("SourceSet")

internal fun Detekt.skipSourcesUnder(buildDirectory: Provider<Directory>) {
    val buildRoot = buildDirectory.get().asFile
    exclude { source -> source.file.startsWith(buildRoot) }
}
