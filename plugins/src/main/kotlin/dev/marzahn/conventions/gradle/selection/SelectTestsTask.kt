package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.ChangedFiles
import dev.marzahn.conventions.gradle.impact.TestImpact
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

interface ModuleSelection {
    @get:Input
    val modulePath: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val impactFile: RegularFileProperty

    @get:OutputFile
    val selectionFile: RegularFileProperty

    @get:OutputFile
    val leftOutFile: RegularFileProperty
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

    @get:Input
    abstract val deviceTestDirectories: SetProperty<String>

    @get:Input
    abstract val otherSourceDirectories: SetProperty<String>

    @get:Input
    abstract val copyPasteBaselines: SetProperty<String>

    @get:Input
    abstract val testBudgetMilliseconds: Property<Long>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val testDurationsFile: RegularFileProperty

    @get:Nested
    abstract val modules: ListProperty<ModuleSelection>

    @get:OutputFile
    abstract val changedBuildFilesFile: RegularFileProperty

    @TaskAction
    fun select() {
        val changedPaths = ChangedFiles.read(changedFiles.get().asFile).map { it.path }
        val build = BuildLayout(
            directoryByModule = directoryByModule.get(),
            includedBuildDirectories = includedBuildDirectories.get(),
            deviceTestDirectories = deviceTestDirectories.get(),
            otherSourceDirectories = otherSourceDirectories.get(),
            copyPasteBaselines = copyPasteBaselines.get(),
        )
        val impactByModule = modules.get().associateWith { TestImpact.read(it.impactFile.get().asFile) }
        val reaches = ChangeReach(
            build = build,
            sources = SourceIndex.read(sourceIndexFile.get().asFile),
            compiledSources = impactByModule.values.flatMapTo(mutableSetOf()) { it.sourceFiles },
        ).of(changedPaths)
        val budget = if (Reach.EveryTest in reaches) Duration.INFINITE else testBudgetMilliseconds.get().milliseconds
        val coveredByModule = impactByModule.mapValues { (module, impact) ->
            impact.testsCoveredBy(reaches).associateBy { ModuleTest(module.modulePath.get(), it.testClass) }
        }
        val durations = TestDurations.readIfRecorded(testDurationsFile.get().asFile)
        val leftOut = coveredByModule.values.flatMap { it.entries }
            .filter { (_, reach) -> reach.holdsFastTests }
            .map { (test, reach) -> CoveredTest(test, reach.distanceTo(reaches), durations[test]) }
            .leftOutBy(budget)
        coveredByModule.forEach { (module, covered) ->
            val (leftOutHere, selected) = covered.keys.partition(leftOut::contains)
            module.selectionFile.writeLines(selected.map { it.testClass })
            module.leftOutFile.writeLines(leftOutHere.map { it.testClass })
        }
        changedBuildFilesFile.writeLines(changedPaths.filter(build::configuresTheBuild))
    }
}

private fun RegularFileProperty.writeLines(lines: List<String>) {
    get().asFile.writeText(lines.joinToString("") { "$it\n" })
}
