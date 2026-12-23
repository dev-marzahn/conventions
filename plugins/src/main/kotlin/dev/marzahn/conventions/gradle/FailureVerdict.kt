package dev.marzahn.conventions.gradle

import dev.marzahn.conventions.gradle.impact.TestImpact
import dev.marzahn.conventions.gradle.impact.TestImpactTask
import dev.marzahn.conventions.gradle.selection.BuildLayout
import dev.marzahn.conventions.gradle.selection.ChangeReach
import dev.marzahn.conventions.gradle.selection.Reach
import dev.marzahn.conventions.gradle.selection.SelectTestsTask
import dev.marzahn.conventions.gradle.selection.SourceIndex
import dev.marzahn.conventions.gradle.selection.testClassesCoveredBy
import groovy.json.JsonOutput
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.registerIfAbsent
import org.gradle.kotlin.dsl.withType

private const val FAILURE_VERDICT_PROPERTY = "conventions.failureVerdict"
private const val VERDICT_PATH_THE_CHECK_READS = "build/flaky-tests/verdict.json"
private const val LONGEST_MESSAGE = 2_000

internal fun Project.registerFailureVerdict(changedFiles: TaskProvider<WriteTextFile>) {
    val isAskedFor = providers.gradleProperty(FAILURE_VERDICT_PROPERTY).map(String::toBooleanStrict)
    if (!isAskedFor.getOrElse(false)) return
    val fastTestRun = gradle.sharedServices.registerIfAbsent("fastTestRun", FastTestRun::class)
    val captureChange = tasks.register<CaptureChangeTask>("captureChange") {
        description = "Keeps what differs from the base branch before the fast tests run and can write files."
        this.fastTestRun.set(fastTestRun)
        this.changedFiles.set(changedFiles.flatMap { it.text })
    }
    val selectTests = tasks.withType<SelectTestsTask>()
    val failureVerdict = tasks.register<FailureVerdictTask>("failureVerdict") {
        description = "Says for each fast test that failed whether the change since the base branch can reach it."
        this.fastTestRun.set(fastTestRun)
        val selection = selectTests.single()
        sourceIndexFile.set(selection.sourceIndexFile)
        directoryByModule.set(selection.directoryByModule)
        includedBuildDirectories.set(selection.includedBuildDirectories)
        verdictFile.set(layout.projectDirectory.file(VERDICT_PATH_THE_CHECK_READS))
    }
    allprojects { leaveFastTestFailuresTo(failureVerdict, captureChange, fastTestRun) }
    gradle.taskGraph.whenReady {
        val testImpacts = allTasks.filterIsInstance<TestImpactTask>().filter { it.enabled }
        failureVerdict.configure {
            impactFileByModule.set(
                testImpacts.associate { it.testClasses.projectPath.get() to it.impactFile.get().asFile },
            )
        }
    }
}

private fun Project.leaveFastTestFailuresTo(
    failureVerdict: TaskProvider<FailureVerdictTask>,
    captureChange: TaskProvider<CaptureChangeTask>,
    fastTestRun: Provider<FastTestRun>,
) {
    val module = path
    val fastTest = tasks.withType<Test>().named { it == "fastTest" }
    fastTest.configureEach {
        dependsOn(captureChange)
        ignoreFailures = true
        doNotTrackState("A failure it lets pass must neither be replayed nor count as up to date.")
        usesService(fastTestRun)
        doFirst { addTestListener(FailureRecorder(module, fastTestRun.get())) }
        finalizedBy(failureVerdict)
    }
    failureVerdict.configure {
        dependsOn(fastTest)
        dependsOn(tasks.withType<TestImpactTask>())
    }
    tasks.named { it == FAST_CHECK_TASK }.configureEach { dependsOn(failureVerdict) }
}

internal data class ModuleTestClass(val module: String, val name: String)

internal class TestFailure(val testClass: ModuleTestClass, val description: String)

internal abstract class FastTestRun : BuildService<BuildServiceParameters.None> {
    private val recordedFailures = ConcurrentLinkedQueue<TestFailure>()

    val failures: List<TestFailure>
        get() = recordedFailures.toList()

    @Volatile
    var changedPathsBefore: Result<List<String>> =
        Result.failure(GradleException("captureChange did not run, so nothing tells what changed before the tests."))

    fun record(failure: TestFailure) {
        recordedFailures += failure
    }
}

@UntrackedTask(because = "It keeps what git says in the build it runs in.")
internal abstract class CaptureChangeTask : DefaultTask() {
    @get:ServiceReference
    abstract val fastTestRun: Property<FastTestRun>

    @get:Internal
    abstract val changedFiles: Property<String>

    @TaskAction
    fun capture() {
        fastTestRun.get().changedPathsBefore =
            runCatching { ChangedFiles.parse(changedFiles.get()).map { it.path } }
    }
}

private class FailureRecorder(private val module: String, private val fastTestRun: FastTestRun) : TestListener {
    override fun beforeSuite(suite: TestDescriptor) = Unit

    override fun beforeTest(testDescriptor: TestDescriptor) = Unit

    override fun afterSuite(suite: TestDescriptor, result: TestResult) = record(suite, result)

    override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) = record(testDescriptor, result)

    private fun record(test: TestDescriptor, result: TestResult) {
        val testClass = ModuleTestClass(module, (test.className ?: test.name).substringBefore('$'))
        val method = test.name.removeSuffix("()")
        result.failures.map { it.details }.forEach { failure ->
            fastTestRun.record(TestFailure(testClass, "$method: ${failure.message ?: failure.className}"))
        }
    }
}

@UntrackedTask(because = "It judges the test failures of the build it runs in.")
internal abstract class FailureVerdictTask : DefaultTask() {
    @get:ServiceReference
    abstract val fastTestRun: Property<FastTestRun>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceIndexFile: RegularFileProperty

    @get:Input
    abstract val directoryByModule: MapProperty<String, String>

    @get:Input
    abstract val includedBuildDirectories: SetProperty<String>

    @get:Internal
    abstract val impactFileByModule: MapProperty<String, File>

    @get:OutputFile
    abstract val verdictFile: RegularFileProperty

    @TaskAction
    fun judge() {
        val failures = fastTestRun.get().failures
        val reachable = if (failures.isEmpty()) emptySet() else namesReachedAcross(failures.map { it.testClass })
        val verdicts = failures.groupBy { it.testClass.name }.toSortedMap().map { (name, failures) ->
            mapOf(
                "test" to name,
                "reachable" to (name in reachable),
                "message" to failures.joinToString("\n") { it.description }.take(LONGEST_MESSAGE),
            )
        }
        verdictFile.get().asFile.writeText(JsonOutput.toJson(mapOf("failures" to verdicts)))
    }

    private fun namesReachedAcross(failed: List<ModuleTestClass>): Set<String> {
        logger.lifecycle(
            "These fast tests failed: ${failed.map { it.name }.toSortedSet().joinToString()}. " +
                "Which of them the change can reach goes to ${verdictFile.get().asFile}.",
        )
        val impactByModule = impactFileByModule.get().filterValues(File::exists)
            .mapValues { (_, file) -> TestImpact.read(file) }
        failIfNotCovered(failed.toSet(), impactByModule)
        val reaches = reachesOfChange(impactByModule.values)
        return impactByModule.values.flatMapTo(mutableSetOf()) { it.testClassesCoveredBy(reaches) }
    }

    private fun failIfNotCovered(failed: Set<ModuleTestClass>, impactByModule: Map<String, TestImpact>) {
        val covered = impactByModule.flatMap { (module, impact) ->
            impact.testClasses.map { ModuleTestClass(module, it.testClass) }
        }
        val unknown = failed - covered.toSet()
        if (unknown.isEmpty()) return
        throw GradleException(
            "No testImpact result covers ${unknown.joinToString { "${it.name} in ${it.module}" }}, so nothing tells " +
                "whether the change can reach these failed tests.",
        )
    }

    private fun reachesOfChange(impacts: Collection<TestImpact>): Set<Reach> {
        val changedPaths = fastTestRun.get().changedPathsBefore.getOrThrow()
        if (changedPaths.isEmpty()) return setOf(Reach.EveryTest)
        return ChangeReach(
            build = BuildLayout(directoryByModule.get(), includedBuildDirectories.get()),
            sources = SourceIndex.read(sourceIndexFile.get().asFile),
            compiledSources = impacts.flatMapTo(mutableSetOf()) { it.sourceFiles },
        ).of(changedPaths)
    }
}
