package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.testing.impact.ConstantUses
import dev.marzahn.conventions.testing.impact.SourceFile
import dev.marzahn.conventions.testing.selection.SourceIndex
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "The index holds the path of each source, so its inputs are absolute paths.")
abstract class IndexSourcesTask : DefaultTask() {
    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.ABSOLUTE)
    abstract val sourcesOfAllModules: ConfigurableFileCollection

    @get:OutputFile
    abstract val sourceIndexFile: RegularFileProperty

    @get:OutputFile
    abstract val constantUsesFile: RegularFileProperty

    @TaskAction
    fun index() {
        val root = rootDirectory.get().asFile
        val sourceByPath = sourcesOfAllModules.files.associate { file ->
            file.relativeTo(root).invariantSeparatorsPath to SourceFile.read(file)
        }
        SourceIndex.of(sourceByPath).writeTo(sourceIndexFile.get().asFile)
        ConstantUses.of(sourceByPath.values).writeTo(constantUsesFile.get().asFile)
    }
}
