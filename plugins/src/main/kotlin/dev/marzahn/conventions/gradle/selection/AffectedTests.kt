package dev.marzahn.conventions.gradle.selection

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import dev.marzahn.conventions.gradle.AFFECTED_CHECK
import dev.marzahn.conventions.gradle.CopyPasteCheck
import dev.marzahn.conventions.gradle.DEBUG_BUILD_TYPE
import dev.marzahn.conventions.gradle.WriteTextFile
import dev.marzahn.conventions.gradle.impact.ModuleClasses
import dev.marzahn.conventions.gradle.impact.TestImpactTask
import dev.marzahn.conventions.testing.SELECTED_TESTS_PROPERTY
import dev.marzahn.conventions.testing.selection.TestRunHistory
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
import org.gradle.kotlin.dsl.withType
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension

private const val INDEX_SOURCES = "indexSources"
private const val SELECT_AFFECTED_TESTS = "selectAffectedTests"
private const val REPORT_TEST_TIME = "reportTestTime"

internal class SelectedTests(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val selectionFile: Provider<RegularFile>,
) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> = listOf("-D$SELECTED_TESTS_PROPERTY=${selectionFile.get().asFile}")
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
    val changeReachInputs = objects.newInstance<ChangeReachInputs>().apply {
        sourceIndexFile.set(indexSources.flatMap { it.sourceIndexFile })
        directoryByModule.set(allprojects.associate { it.path to pathFromRoot(it.projectDir) })
        includedBuildDirectories.set(gradle.includedBuilds.map { pathFromRoot(it.projectDir) })
        deviceTestDirectories.set(provider { sourceDirectoriesOfAllModules { it.holdsDeviceTests } })
        otherSourceDirectories.set(provider { sourceDirectoriesOfAllModules { !it.holdsDeviceTests } })
        copyPasteBaselines.set(provider { copyPasteBaselinesOfAllModules() })
    }
    tasks.register<SelectTestsTask>(SELECT_AFFECTED_TESTS) {
        description = "Selects the fast tests the changed files can reach."
        this.changedFiles.set(changedFiles.flatMap { it.file })
        changeReach.set(changeReachInputs)
        changedBuildFilesFile.set(changedBuildFiles)
    }
}

internal fun Project.registerTestTimeReport() {
    val rootDirectory = layout.projectDirectory.asFile
    val gitDirectoryAndPathInRepository = providers.exec {
        workingDir(rootDirectory)
        commandLine("git", "rev-parse", "--git-common-dir", "--show-prefix")
    }.standardOutput.asText.map { it.lines() }
    val reportTestTime = tasks.register<ReportTestTimeTask>(REPORT_TEST_TIME) {
        description = "Keeps how long the tests of this run took and reports the p90 of the latest runs."
        testTimes.set(this@registerTestTimeReport.testTimes)
        historyDirectory.set(
            layout.dir(
                gitDirectoryAndPathInRepository.map { (gitDirectory, pathInRepository) ->
                    TestRunHistory.directoryIn(rootDirectory.resolve(gitDirectory), pathInRepository)
                },
            ),
        )
    }
    val affectedCheck = absoluteProjectPath(AFFECTED_CHECK)
    gradle.taskGraph.whenReady {
        val isAffectedCheck = hasTask(affectedCheck)
        reportTestTime.configure { enabled = isAffectedCheck }
    }
}

private val Project.testTimes: Provider<TestTimes>
    get() = gradle.sharedServices.registerIfAbsent("affectedTestTimes", TestTimes::class)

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

private fun Project.sourceDirectoriesOfAllModules(isWanted: (SourceSetDirectories) -> Boolean): Set<String> =
    allprojects.flatMap { it.sourceSetDirectories() }
        .filter(isWanted)
        .flatMapTo(mutableSetOf()) { it.directories.map(::pathFromRoot) }

private fun Project.copyPasteBaselinesOfAllModules(): Set<String> =
    allprojects.flatMap { it.tasks.withType<CopyPasteCheck>() }
        .flatMapTo(mutableSetOf()) { it.baselineFiles.files.map(::pathFromRoot) }

private fun Project.pathFromRoot(directory: File): String = directory.relativeTo(rootDir).invariantSeparatorsPath

internal fun Project.runOnlyAffectedTests(affectedTest: TaskProvider<Test>) {
    val selectedTests = layout.buildDirectory.file("affected-check/selected-tests.txt")
    val selection = objects.newInstance<ModuleSelection>()
    selection.impactFile.set(registerTestImpact(affectedTest).flatMap { it.impactFile })
    selection.selectionFile.set(selectedTests)
    val selectTests = rootProject.tasks.named<SelectTestsTask>(SELECT_AFFECTED_TESTS) { modules.add(selection) }
    val reportTestTime = rootProject.tasks.named(REPORT_TEST_TIME)
    val module = path
    val testTimes = testTimes
    val slowCheckNotice = gradle.sharedServices.registerIfAbsent("slowCheckNotice", SlowCheckNotice::class) {
        parameters.changedBuildFilesFile.set(changedBuildFiles)
    }
    affectedTest.configure {
        dependsOn(selectTests)
        finalizedBy(reportTestTime)
        jvmArgumentProviders.add(SelectedTests(selectedTests))
        failOnNoDiscoveredTests.set(false)
        usesService(slowCheckNotice)
        usesService(testTimes)
        doFirst {
            slowCheckNotice.get().giveOncePerBuild()
            addTestListener(TestTimeRecorder(module, testTimes.get()))
        }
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
