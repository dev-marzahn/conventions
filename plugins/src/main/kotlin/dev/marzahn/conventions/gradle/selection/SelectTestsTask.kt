package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.ChangedFiles
import dev.marzahn.conventions.gradle.impact.TestImpact
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

interface ModuleSelection {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val impactFile: RegularFileProperty

    @get:OutputFile
    val selectionFile: RegularFileProperty
}

@DisableCachingByDefault(because = "Selecting tests is cheaper than fetching the selection from a cache.")
abstract class SelectTestsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val changedFiles: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceIndexFile: RegularFileProperty

    @get:Input
    abstract val directoryByModule: MapProperty<String, String>

    @get:Input
    abstract val includedBuildDirectories: SetProperty<String>

    @get:Nested
    abstract val modules: ListProperty<ModuleSelection>

    @get:OutputFile
    abstract val changedBuildFilesFile: RegularFileProperty

    @TaskAction
    fun select() {
        val changedPaths = ChangedFiles.read(changedFiles.get().asFile).map { it.path }
        val build = BuildLayout(directoryByModule.get(), includedBuildDirectories.get())
        val impactBySelectionFile = modules.get()
            .associate { it.selectionFile.get().asFile to TestImpact.read(it.impactFile.get().asFile) }
        val reaches = ChangeReach(
            build = build,
            sources = SourceIndex.read(sourceIndexFile.get().asFile),
            compiledSources = impactBySelectionFile.values.flatMapTo(mutableSetOf()) { it.sourceFiles },
        ).of(changedPaths)
        impactBySelectionFile.forEach { (selectionFile, impact) ->
            selectionFile.writeText(impact.testClassesCoveredBy(reaches).joinToString("") { "$it\n" })
        }
        changedBuildFilesFile.get().asFile
            .writeText(changedPaths.filter(build::configuresTheBuild).joinToString("") { "$it\n" })
    }
}
