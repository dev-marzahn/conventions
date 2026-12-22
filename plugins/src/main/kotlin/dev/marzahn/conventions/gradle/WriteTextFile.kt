package dev.marzahn.conventions.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Writing a short text file is cheaper than fetching it from a cache.")
internal abstract class WriteTextFile : DefaultTask() {
    @get:Input
    abstract val text: Property<String>

    @get:OutputFile
    abstract val file: RegularFileProperty

    @TaskAction
    fun write() {
        file.get().asFile.writeText(text.get())
    }
}
