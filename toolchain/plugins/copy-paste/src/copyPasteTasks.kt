package dev.marzahn.conventions.toolchain.copypaste

import dev.marzahn.conventions.duplicates.DuplicateReport
import dev.marzahn.conventions.duplicates.findDuplicates
import dev.marzahn.conventions.duplicates.readBaseline
import java.io.File
import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.PlatformSources
import org.jetbrains.amper.plugins.TaskAction

@TaskAction
fun reportDuplicates(moduleFolder: String, @Input mainSources: PlatformSources, @Output report: Path) {
    val duplicates = findDuplicates(mainSources.kotlinFilesInGradleOrder(), File(moduleFolder))
    duplicates.writeTo(report.createParentDirectories().toFile())
}

@TaskAction
fun checkDuplicates(
    moduleName: String,
    @Input mainSources: PlatformSources,
    @Input report: Path,
    @Input(inferTaskDependency = false) baseline: Path,
) {
    if (mainSources.kotlinFilesInGradleOrder().isEmpty()) {
        println("The copy-paste check found no Kotlin main code to read in $moduleName.")
    }
    val accepted = readBaseline(baseline.toFile()).map(::withoutSourceFolders)
    val current = DuplicateReport.readFrom(report.toFile()).withKeys(::withoutSourceFolders)
    current.newSince(accepted).failureIfAny()?.let { error("$moduleName: $it") }
}

@TaskAction
fun writeBaseline(@Input report: Path, @Output baseline: Path) {
    DuplicateReport.readFrom(report.toFile()).writeBaselineTo(baseline.createParentDirectories().toFile())
}
