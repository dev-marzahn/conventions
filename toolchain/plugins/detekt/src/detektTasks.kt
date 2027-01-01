package dev.marzahn.conventions.toolchain.detekt

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.spi.ToolProvider
import kotlin.io.path.Path
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteExisting
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.pathString
import kotlin.io.path.readLines
import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.Platform
import org.jetbrains.amper.plugins.TaskAction

@TaskAction(executionAvoidance = ExecutionAvoidance.Disabled)
fun lookAtModule(@Input code: ModuleCode, @Output baselines: Path) {
    if (code.analyses(Scope.WholeModule).isEmpty()) {
        println("${code.moduleName}: detekt found no Kotlin code for the JVM or Android to read.")
    }
    val projectFolder = Path(code.projectFolder)
    ModuleFile(code.moduleFile).minSdksDetektMisses(projectFolder).forEach { missed ->
        println(
            "${code.moduleName}: detekt doesn't see the minSdk in ${missed.block} of " +
                "${projectFolder.relativize(missed.file)} and checks the Android code for minSdk ${code.minSdk}. " +
                "Move it to settings.",
        )
    }
    copyBaselines(from = Path(code.moduleFolder), to = baselines.createDirectories())
}

@TaskAction
fun runDetekt(
    @Input code: ModuleCode,
    @Input(inferTaskDependency = false) configs: List<Path>,
    @Input baselines: Path,
    @Input(inferTaskDependency = false) listOfFiles: Path?,
    @Output reports: Path,
) = detektLoadedOncePerProcess().check(code, configs, baselines, listOfFiles, reports)

@TaskAction
fun writeBaselines(@Input code: ModuleCode, @Input(inferTaskDependency = false) configs: List<Path>) =
    detektLoadedOncePerProcess().writeBaselines(code, configs)

internal fun ToolProvider.check(
    code: ModuleCode,
    configs: List<Path>,
    baselines: Path,
    listOfFiles: Path?,
    reports: Path,
) {
    reports.createDirectories()
    val scope = if (listOfFiles == null) {
        Scope.WholeModule
    } else {
        Scope.ListedFiles(listOfFiles.readLines().map { Path(code.projectFolder).resolve(it) }.toSet())
    }
    val withProblems = code.analyses(scope).filter { analysis ->
        val baseline = (analysis.names.map { "detekt-baseline-$it.xml" } + "detekt-baseline.xml")
            .map { baselines / it }
            .firstOrNull { it.exists() }
        findsProblems(
            code,
            analysis,
            configs,
            listOf("--report", "checkstyle:${reports / "${analysis.name}.xml"}") +
                baseline?.let { listOf("--baseline", it.pathString) }.orEmpty(),
        )
    }
    check(withProblems.isEmpty()) {
        "${code.moduleName}: detekt found problems in ${withProblems.joinToString { it.name }}"
    }
}

internal fun ToolProvider.writeBaselines(code: ModuleCode, configs: List<Path>) {
    code.analyses(Scope.WholeModule).forEach { analysis ->
        val baseline = Path(code.moduleFolder) / "detekt-baseline-${analysis.name}.xml"
        findsProblems(code, analysis, configs, listOf("--create-baseline", "--baseline", baseline.pathString))
    }
}

private fun ToolProvider.findsProblems(
    code: ModuleCode,
    analysis: Analysis,
    configs: List<Path>,
    outputArguments: List<String>,
): Boolean = inWorkFolder { workFolder ->
    val classes = analysis.classesToRead(workFolder)
    val allConfigs = code.configsFor(analysis, classes, configs, workFolder)
    findsProblems(outputArguments + code.arguments(analysis, classes.all, allConfigs))
}

private fun ModuleCode.arguments(analysis: Analysis, ownClasses: List<Path>, configs: List<Path>): List<String> {
    fun List<Path>.asPath() = joinToString(File.pathSeparator)
    return listOf(
        "--input", analysis.files.asPath(),
        "--base-path", projectFolder,
        "--config", configs.asPath(),
        "--build-upon-default-config",
        "--analysis-mode", "full",
        "--classpath", (ownClasses + analysis.libraries).asPath(),
    ) + ruleSets.resolvedFiles.flatMap { listOf("--plugins", it.pathString) } +
        compiler.detektArguments() +
        "--" +
        listOfNotNull(
            "-Xfriend-paths=${ownClasses.joinToString(",")}",
            "-Xmulti-platform".takeIf { isMultiplatform },
            "-no-jdk".takeIf { analysis.platform == Platform.Android },
        ) +
        compiler.compilerArguments(analysis.isTest)
}

private fun copyBaselines(from: Path, to: Path) {
    val baselines = from.listDirectoryEntries("detekt-baseline*.xml")
    val names = baselines.map { it.name }
    to.listDirectoryEntries().filter { it.name !in names }.forEach(Path::deleteExisting)
    baselines.forEach { baseline ->
        val copy = to / baseline.name
        if (!copy.exists() || Files.mismatch(baseline, copy) >= 0) baseline.copyTo(copy, overwrite = true)
    }
}

private fun <T> inWorkFolder(action: (Path) -> T): T {
    val folder = createTempDirectory("detekt")
    return try {
        action(folder)
    } finally {
        folder.toFile().deleteRecursively()
    }
}
