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
    val duplicates = findDuplicates(mainSources.kotlinFiles(), File(moduleFolder))
    duplicates.writeTo(report.createParentDirectories().toFile())
}

@TaskAction
fun checkDuplicates(
    moduleName: String,
    moduleFolder: String,
    @Input mainSources: PlatformSources,
    @Input report: Path,
    @Input(inferTaskDependency = false) baseline: Path,
) {
    if (mainSources.kotlinFiles().isEmpty()) {
        println("The copy-paste check found no Kotlin main code to read in $moduleName.")
    }
    val accepted = readBaseline(baseline.toFile()).map(::withoutSourceFolders)
    fun DuplicateReport.newCopies() = withKeys(::withoutSourceFolders).newSince(accepted)
    val inOrderOfPaths = DuplicateReport.readFrom(report.toFile()).newCopies()
    if (inOrderOfPaths.size == 0) return
    val inOrderOfGradleFolders =
        findDuplicates(mainSources.kotlinFilesInOrderOfGradleFolders(), File(moduleFolder)).newCopies()
    val failure = minOf(inOrderOfPaths, inOrderOfGradleFolders, compareBy { it.size }).failureIfAny()
    check(failure == null) { "$moduleName: $failure" }
}

@TaskAction
fun writeBaseline(@Input report: Path, @Output baseline: Path) {
    DuplicateReport.readFrom(report.toFile()).writeBaselineTo(baseline.createParentDirectories().toFile())
}
