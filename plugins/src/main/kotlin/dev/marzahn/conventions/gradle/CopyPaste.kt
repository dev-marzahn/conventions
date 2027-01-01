package dev.marzahn.conventions.gradle

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import dev.marzahn.conventions.duplicates.DuplicateReport
import dev.marzahn.conventions.duplicates.MINIMUM_TOKENS
import dev.marzahn.conventions.duplicates.findDuplicates
import dev.marzahn.conventions.duplicates.readBaseline
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.util.PatternFilterable
import org.gradle.kotlin.dsl.listProperty
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.the
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation

private fun Project.handWrittenRoot(directory: File, vararg filters: PatternFilterable): KotlinSourceRoot? {
    val buildDirectory = layout.buildDirectory.get().asFile
    if (directory.startsWith(buildDirectory)) return null
    val kotlinFiles: FileTree = fileTree(directory) {
        include("**/*.kt")
        exclude { it.file.startsWith(buildDirectory) }
    }
    return KotlinSourceRoot(
        path = directory.relativeTo(projectDir).invariantSeparatorsPath,
        files = filters.fold(kotlinFiles, FileTree::matching),
    )
}

private fun Project.handWrittenRoots(sources: SourceDirectorySet): List<KotlinSourceRoot> =
    sources.srcDirTrees.mapNotNull { handWrittenRoot(it.dir, it.patterns, sources.filter) }

private fun Project.mainKotlinRoots(): Provider<List<KotlinSourceRoot>> {
    val roots = objects.listProperty<KotlinSourceRoot>()
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        val main = the<KotlinJvmProjectExtension>().sourceSets.named("main")
        roots.addAll(main.map { handWrittenRoots(it.kotlin) })
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        val kotlin = the<KotlinMultiplatformExtension>()
        roots.addAll(provider {
            kotlin.targets.flatMap { target ->
                target.compilations.findByName(KotlinCompilation.MAIN_COMPILATION_NAME)
                    ?.allKotlinSourceSets.orEmpty()
            }.distinct().flatMap { handWrittenRoots(it.kotlin) }
        })
    }
    pluginManager.withPlugin("com.android.application") {
        the<ApplicationAndroidComponentsExtension>().onVariants { variant ->
            listOfNotNull(variant.sources.kotlin?.static, variant.sources.java?.static).forEach { static ->
                roots.addAll(static.map { directories -> directories.mapNotNull { handWrittenRoot(it.asFile) } })
            }
        }
    }
    return roots
}

internal fun Project.registerCopyPasteCheck(): TaskProvider<CopyPasteCheck> {
    val baseline = layout.projectDirectory.file("config/cpd/baseline.txt")
    val mainRoots = mainKotlinRoots()
    val scan = tasks.register<CopyPasteScan>("cpdReport") {
        sourceRoot.set(layout.projectDirectory)
        sourceRoots.set(mainRoots)
        report.set(layout.buildDirectory.file("reports/cpd/duplicates.txt"))
    }
    val writeBaseline = tasks.register("cpdBaseline") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Replaces this module's baseline with its current Kotlin duplicates."
        val report = scan.flatMap { it.report }
        inputs.file(report)
        outputs.file(baseline)
        doLast { DuplicateReport.readFrom(report.get().asFile).writeBaselineTo(baseline.asFile) }
    }
    return tasks.register<CopyPasteCheck>("cpdCheck") {
        mustRunAfter(writeBaseline)
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Fails on new duplicate Kotlin blocks of at least $MINIMUM_TOKENS tokens."
        report.set(scan.flatMap { it.report })
        baselineFiles.from(baseline)
    }
}

class KotlinSourceRoot(
    @get:Input val path: String,
    @get:InputFiles @get:IgnoreEmptyDirectories @get:PathSensitive(PathSensitivity.RELATIVE) val files: FileTree,
)

@CacheableTask
abstract class CopyPasteScan : DefaultTask() {
    @get:Internal
    abstract val sourceRoot: DirectoryProperty

    @get:Nested
    abstract val sourceRoots: ListProperty<KotlinSourceRoot>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun scan() {
        val files = sourceRoots.get().flatMap { it.files.files }.distinct().sorted()
        findDuplicates(files, sourceRoot.get().asFile).writeTo(report.get().asFile)
    }
}

@DisableCachingByDefault(because = "Only compares the cached report with the baseline")
abstract class CopyPasteCheck : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val report: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val baselineFiles: ConfigurableFileCollection

    @TaskAction
    fun verify() {
        val accepted = readBaseline(baselineFiles.singleFile)
        val current = DuplicateReport.readFrom(report.get().asFile)
        current.newSince(accepted).failureIfAny()?.let { throw GradleException(it) }
    }
}
