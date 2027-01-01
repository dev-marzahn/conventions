package dev.marzahn.conventions.gradle

import dev.detekt.gradle.Detekt
import dev.marzahn.conventions.testing.selection.ChangedFiles
import java.io.File
import org.gradle.api.NamedDomainObjectCollection
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.FileTreeElement
import org.gradle.api.provider.Provider
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.findByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

internal const val CHANGED_ONLY_SUFFIX = "Changed"

private const val DETEKT_CHANGED_TASK = "detektChanged"

internal fun Project.registerChangedDetekt(
    wholeModuleTasks: NamedDomainObjectCollection<Detekt>,
    sharedConfig: TaskProvider<WriteTextFile>,
) {
    val changedOnlyConfig = registerChangedOnlyDetektConfig()
    tasks.addRule("Pattern: detekt<Compilation>$CHANGED_ONLY_SUFFIX: Runs detekt<Compilation> on the changed files.") {
        val wholeModuleTask = removeSuffix(CHANGED_ONLY_SUFFIX)
        if (wholeModuleTask != this && wholeModuleTask in wholeModuleTasks.names) {
            registerChangedOnly(wholeModuleTask, sharedConfig, changedOnlyConfig).get()
        }
    }
    val detektChanged = tasks.register(DETEKT_CHANGED_TASK) {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Runs the typed detekt of check on the Kotlin files that differ from the base branch."
        dependsOn(provider { wholeModuleTasks.names.map { "$it$CHANGED_ONLY_SUFFIX" } })
    }
    rootProject.tasks.named(AFFECTED_CHECK) { dependsOn(detektChanged) }
}

private fun Project.registerChangedOnly(
    wholeModuleTask: String,
    sharedConfig: TaskProvider<WriteTextFile>,
    changedOnlyConfig: TaskProvider<WriteTextFile>,
): TaskProvider<Detekt> {
    val changedFilesTask = rootProject.tasks.named<WriteTextFile>(CHANGED_FILES_TASK)
    val rootDirectory = rootDir
    val changedFiles = changedFilesTask.flatMap { it.file }.map { list ->
        ChangedFiles.read(list.asFile).map { rootDirectory.resolve(it.path).normalize() }.toSet()
    }
    val unchangedClassesConfigTask = compilationAnalysedBy(wholeModuleTask)?.let { compilation ->
        registerUnchangedClassesConfig(wholeModuleTask, compilation)
    }
    return tasks.register<Detekt>("$wholeModuleTask$CHANGED_ONLY_SUFFIX") {
        description = "Runs $wholeModuleTask on the files that differ from the base branch."
        analyseLike(tasks.named<Detekt>(wholeModuleTask).get())
        parallel.set(false)
        config.from(changedOnlyConfig)
        unchangedClassesConfigTask?.let { config.from(it) }
        dependsOn(changedFilesTask)
        writeReportsTo(conventionsDetektDirectory,neverEmptyAfter = sharedConfig)
        include("**/*.kt", "**/*.kts")
        exclude(UnchangedFile(changedFiles))
    }
}

private fun Detekt.writeReportsTo(directory: Provider<Directory>, neverEmptyAfter: TaskProvider<WriteTextFile>) {
    dependsOn(neverEmptyAfter)
    val reportsByExtension = mapOf(
        "xml" to reports.checkstyle,
        "html" to reports.html,
        "md" to reports.markdown,
        "sarif" to reports.sarif,
    )
    reportsByExtension.forEach { (extension, report) ->
        report.outputLocation.set(directory.map { it.file("$name.$extension") })
    }
}

private fun Project.compilationAnalysedBy(detektTask: String): KotlinCompilation<*>? =
    compilationsWithDetektTask().singleOrNull { (task, _) -> task == detektTask }?.second

private fun Project.compilationsWithDetektTask(): List<Pair<String, KotlinCompilation<*>>> =
    when (val kotlin = extensions.findByType<KotlinBaseExtension>()) {
        is KotlinMultiplatformExtension -> kotlin.targets.flatMap { target ->
            target.compilations.map { detektTaskName(kmpCompilationSuffix(it.name, target.name)) to it }
        }
        is KotlinJvmExtension -> kotlin.target.compilations.map { detektTaskName(it.name) to it }
        is KotlinAndroidExtension -> kotlin.target.compilations.map { detektTaskName(it.name) to it }
        else -> emptyList()
    }

private fun Project.registerUnchangedClassesConfig(
    wholeModuleTask: String,
    compilation: KotlinCompilation<*>,
): TaskProvider<WriteTextFile> {
    val classes = tasks.named<KotlinJvmCompile>(compilation.compileKotlinTaskName).flatMap { it.destinationDirectory }
    return tasks.register<WriteTextFile>("write${wholeModuleTask.capitalized()}UnchangedClassesConfig") {
        description = "Writes where the detekt rules find the classes of the files $wholeModuleTask " +
            "analyses and $wholeModuleTask$CHANGED_ONLY_SUFFIX doesn't."
        text.set(classes.map { unchangedClassesConfig(it.asFile) })
        file.set(conventionsDetektDirectory.map { it.file("$wholeModuleTask-unchanged-classes.yml") })
    }
}

private fun unchangedClassesConfig(classes: File): String =
    """
    |conventions:
    |  NewApi:
    |    unchangedClasses: [${classes.path.yamlQuoted()}]
    |  RestatedDesignValue:
    |    unchangedClasses: [${classes.path.yamlQuoted()}]
    |
    """.trimMargin()

private class UnchangedFile(private val changedFiles: Provider<Set<File>>) : Spec<FileTreeElement> {
    @Transient
    private var changedFilesOnceRead: Set<File>? = null

    override fun isSatisfiedBy(element: FileTreeElement): Boolean =
        !element.isDirectory && element.file !in readOnce()

    private fun readOnce(): Set<File> =
        changedFilesOnceRead ?: changedFiles.get().also { changedFilesOnceRead = it }
}

private fun explicitApiArguments(task: Detekt): List<String> =
    listOfNotNull(task.inputs.properties["explicitApi"]).map { mode -> "-Xexplicit-api=$mode" }

private fun Detekt.analyseLike(other: Detekt) {
    setSource(other.source)
    detektClasspath.setFrom(other.detektClasspath)
    pluginClasspath.setFrom(other.pluginClasspath)
    config.setFrom(other.config)
    baseline.set(other.baseline)
    libraries.setFrom(other.libraries)
    friendPaths.setFrom(other.friendPaths)
    apiVersion.set(other.apiVersion)
    languageVersion.set(other.languageVersion)
    jvmTarget.set(other.jvmTarget)
    jdkHome.set(other.jdkHome)
    noJdk.set(other.noJdk)
    optIn.set(other.optIn)
    freeCompilerArgs.set(other.freeCompilerArgs)
    freeCompilerArgs.addAll(explicitApiArguments(other))
    multiPlatformEnabled.set(other.multiPlatformEnabled)
    basePath.set(other.basePath)
    buildUponDefaultConfig.set(other.buildUponDefaultConfig)
    disableDefaultRuleSets.set(other.disableDefaultRuleSets)
    allRules.set(other.allRules)
    autoCorrect.set(other.autoCorrect)
    ignoreFailures.set(other.ignoreFailures)
    failOnSeverity.set(other.failOnSeverity)
    debug.set(other.debug)
}
