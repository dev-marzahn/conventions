package dev.marzahn.conventions.gradle.selection

import dev.marzahn.conventions.gradle.impact.TestImpact
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

interface ChangeReachInputs {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val sourceIndexFile: RegularFileProperty

    @get:Input
    val directoryByModule: MapProperty<String, String>

    @get:Input
    val includedBuildDirectories: SetProperty<String>

    @get:Input
    val deviceTestDirectories: SetProperty<String>

    @get:Input
    val otherSourceDirectories: SetProperty<String>

    @get:Input
    val copyPasteBaselines: SetProperty<String>
}

internal fun ChangeReachInputs.buildLayout() = BuildLayout(
    directoryByModule = directoryByModule.get(),
    includedBuildDirectories = includedBuildDirectories.get(),
    deviceTestDirectories = deviceTestDirectories.get(),
    otherSourceDirectories = otherSourceDirectories.get(),
    copyPasteBaselines = copyPasteBaselines.get(),
)

internal fun ChangeReachInputs.reachesOf(changedPaths: List<String>, impacts: Collection<TestImpact>): Set<Reach> =
    ChangeReach(
        build = buildLayout(),
        sources = SourceIndex.read(sourceIndexFile.get().asFile),
        compiledSources = impacts.flatMapTo(mutableSetOf()) { it.sourceFiles },
    ).of(changedPaths)
