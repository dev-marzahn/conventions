package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.testing.impact.TestImpact
import dev.marzahn.conventions.testing.selection.ChangedFiles
import dev.marzahn.conventions.testing.selection.testsCoveredBy
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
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

    @get:Nested
    abstract val changeReach: Property<ChangeReachInputs>

    @get:Nested
    abstract val modules: ListProperty<ModuleSelection>

    @get:OutputFile
    abstract val changedBuildFilesFile: RegularFileProperty

    @TaskAction
    fun select() {
        val changedPaths = ChangedFiles.read(changedFiles.get().asFile).map { it.path }
        val impactByModule = modules.get().associateWith { TestImpact.read(it.impactFile.get().asFile) }
        val reaches = changeReach.get().reachesOf(changedPaths, impactByModule.values)
        impactByModule.forEach { (module, impact) ->
            module.selectionFile.writeLines(impact.testsCoveredBy(reaches).map { it.testClass })
        }
        changedBuildFilesFile.writeLines(changedPaths.filter(changeReach.get().buildLayout()::configuresTheBuild))
    }
}

private fun RegularFileProperty.writeLines(lines: List<String>) {
    get().asFile.writeText(lines.joinToString("") { "$it\n" })
}
