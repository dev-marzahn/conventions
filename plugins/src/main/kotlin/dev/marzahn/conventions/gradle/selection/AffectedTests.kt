package dev.marzahn.conventions.gradle.selection

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import dev.marzahn.conventions.gradle.AFFECTED_CHECK
import dev.marzahn.conventions.gradle.DEBUG_BUILD_TYPE
import dev.marzahn.conventions.gradle.WriteTextFile
import dev.marzahn.conventions.gradle.impact.ModuleClasses
import dev.marzahn.conventions.gradle.impact.TestImpactTask
import java.io.File
import java.util.concurrent.Callable
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.newInstance
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.registerIfAbsent
import org.gradle.kotlin.dsl.the
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension

private const val INDEX_SOURCES = "indexSources"
private const val SELECT_AFFECTED_TESTS = "selectAffectedTests"

internal class SelectedTests(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val selectionFile: Provider<RegularFile>,
) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> = listOf("-Dconventions.selectedTests=${selectionFile.get().asFile}")
}

internal fun Project.registerTestSelection(changedFiles: TaskProvider<WriteTextFile>) {
    val writtenSources = files(allprojects.map { it.layout.projectDirectory.dir("src") })
    val compiledSources = files()
    allprojects { compiledSources.fromKotlinSourcesOf(this) }
    val indexSources = tasks.register<IndexSourcesTask>(INDEX_SOURCES) {
        description = "Lists the source files of every module and the constants each one names."
        rootDirectory.set(layout.projectDirectory)
        sourcesOfAllModules.from(
            (writtenSources + compiledSources).asFileTree.matching { include("**/*.kt", "**/*.java") },
        )
        sourceIndexFile.set(layout.buildDirectory.file("affected-check/source-index.txt"))
        constantUsesFile.set(layout.buildDirectory.file("affected-check/constant-uses.txt"))
    }
    tasks.register<SelectTestsTask>(SELECT_AFFECTED_TESTS) {
        description = "Selects the fast tests the changed files can reach."
        this.changedFiles.set(changedFiles.flatMap { it.file })
        sourceIndexFile.set(indexSources.flatMap { it.sourceIndexFile })
        directoryByModule.set(allprojects.associate { it.path to pathFromRoot(it.projectDir) })
        includedBuildDirectories.set(gradle.includedBuilds.map { pathFromRoot(it.projectDir) })
        changedBuildFilesFile.set(changedBuildFiles)
    }
}

private val Project.changedBuildFiles: Provider<RegularFile>
    get() = rootProject.layout.buildDirectory.file("affected-check/changed-build-files.txt")

private fun ConfigurableFileCollection.fromKotlinSourcesOf(module: Project) {
    listOf("org.jetbrains.kotlin.jvm", "org.jetbrains.kotlin.multiplatform").forEach { kotlinPlugin ->
        module.pluginManager.withPlugin(kotlinPlugin) {
            module.the<KotlinProjectExtension>().sourceSets.all { this@fromKotlinSourcesOf.from(kotlin) }
        }
    }
    module.pluginManager.withPlugin("com.android.application") {
        val androidComponents = module.the<ApplicationAndroidComponentsExtension>()
        androidComponents.onVariants(androidComponents.selector().withBuildType(DEBUG_BUILD_TYPE)) { variant ->
            variant.sources.kotlin?.let { from(it.all) }
        }
    }
}

private fun Project.pathFromRoot(directory: File): String = directory.relativeTo(rootDir).invariantSeparatorsPath

internal fun Project.runOnlyAffectedTests(affectedTest: TaskProvider<Test>) {
    val selectedTests = layout.buildDirectory.file("affected-check/selected-tests.txt")
    val selection = objects.newInstance<ModuleSelection>()
    selection.impactFile.set(registerTestImpact(affectedTest).flatMap { it.impactFile })
    selection.selectionFile.set(selectedTests)
    val selectTests = rootProject.tasks.named<SelectTestsTask>(SELECT_AFFECTED_TESTS) { modules.add(selection) }
    val slowCheckNotice = gradle.sharedServices.registerIfAbsent("slowCheckNotice", SlowCheckNotice::class) {
        parameters.changedBuildFilesFile.set(changedBuildFiles)
    }
    affectedTest.configure {
        dependsOn(selectTests)
        jvmArgumentProviders.add(SelectedTests(selectedTests))
        failOnNoDiscoveredTests.set(false)
        usesService(slowCheckNotice)
        doFirst { slowCheckNotice.get().giveOncePerBuild() }
    }
    rootProject.tasks.named(AFFECTED_CHECK) { dependsOn(affectedTest) }
}

private fun Project.registerTestImpact(affectedTest: TaskProvider<Test>): TaskProvider<TestImpactTask> =
    tasks.register<TestImpactTask>("testImpact") {
        description = "Lists the source files each test class reaches."
        val testClassDirectories = files(Callable { affectedTest.get().testClassesDirs })
        val classPath = files(Callable { affectedTest.get().classpath })
        dependsOn(classPath)
        testClasses.projectPath.set(project.path)
        testClasses.classes.from(testClassDirectories)
        mainClassesInClassPathOrder.set(moduleClassesIn(classPath - testClassDirectories))
        constantUsesFile.set(rootProject.tasks.named<IndexSourcesTask>(INDEX_SOURCES).flatMap { it.constantUsesFile })
        impactFile.set(layout.buildDirectory.file("affected-check/test-impact.txt"))
    }

private fun Project.moduleClassesIn(classPath: FileCollection): Provider<List<ModuleClasses>> {
    val buildDirectoryByModule = rootProject.allprojects.associate { it.path to it.layout.buildDirectory }
    val objects = objects
    return classPath.elements.map { entries ->
        entries.mapNotNull { entry ->
            buildDirectoryByModule.moduleThatBuilt(entry.asFile)?.let { module ->
                objects.newInstance<ModuleClasses>().apply {
                    projectPath.set(module)
                    classes.from(entry)
                }
            }
        }
    }
}

private fun Map<String, Provider<Directory>>.moduleThatBuilt(file: File): String? =
    mapValues { (_, buildDirectory) -> buildDirectory.get().asFile }
        .filterValues(file::startsWith)
        .maxByOrNull { (_, buildDirectory) -> buildDirectory.path.length }
        ?.key
