package dev.marzahn.conventions.gradle

import dev.detekt.gradle.Detekt
import java.io.File
import org.gradle.api.NamedDomainObjectCollection
import org.gradle.api.Project
import org.gradle.api.file.FileTreeElement
import org.gradle.api.provider.Provider
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.language.base.plugins.LifecycleBasePlugin

internal const val CHANGED_ONLY_SUFFIX = "Changed"

private const val DETEKT_CHANGED_TASK = "detektChanged"

internal fun Project.registerChangedDetekt(wholeModuleTasks: NamedDomainObjectCollection<Detekt>) {
    tasks.addRule("Pattern: detekt<Compilation>$CHANGED_ONLY_SUFFIX: Runs detekt<Compilation> on the changed files.") {
        val wholeModuleTask = removeSuffix(CHANGED_ONLY_SUFFIX)
        if (wholeModuleTask != this && wholeModuleTask in wholeModuleTasks.names) {
            registerChangedOnly(wholeModuleTask).get()
        }
    }
    val detektChanged = tasks.register(DETEKT_CHANGED_TASK) {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Runs the typed detekt of check on the Kotlin files that differ from the base branch."
        dependsOn(provider { wholeModuleTasks.names.map { "$it$CHANGED_ONLY_SUFFIX" } })
    }
    rootProject.tasks.named(AFFECTED_CHECK) { dependsOn(detektChanged) }
}

private fun Project.registerChangedOnly(wholeModuleTask: String): TaskProvider<Detekt> {
    val changedFilesTask = rootProject.tasks.named<WriteTextFile>(CHANGED_FILES_TASK)
    val rootDirectory = rootDir
    val changedFiles = changedFilesTask.flatMap { it.file }.map { list ->
        ChangedFiles.read(list.asFile).map { rootDirectory.resolve(it.path).normalize() }.toSet()
    }
    return tasks.register<Detekt>("$wholeModuleTask$CHANGED_ONLY_SUFFIX") {
        description = "Runs $wholeModuleTask on the files that differ from the base branch."
        analyseLike(tasks.named<Detekt>(wholeModuleTask).get())
        dependsOn(changedFilesTask)
        include("**/*.kt", "**/*.kts")
        exclude(UnchangedFile(changedFiles))
    }
}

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
    parallel.set(other.parallel)
    debug.set(other.debug)
}
