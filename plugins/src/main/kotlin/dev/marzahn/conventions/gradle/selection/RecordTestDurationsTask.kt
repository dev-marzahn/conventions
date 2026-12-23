package dev.marzahn.conventions.gradle.selection

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

interface ModuleTestResults {
    @get:Input
    val modulePath: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    val junitXmlFiles: ConfigurableFileCollection
}

@DisableCachingByDefault(because = "Reading the test results is cheaper than fetching the durations from a cache.")
abstract class RecordTestDurationsTask : DefaultTask() {
    @get:Nested
    abstract val modules: ListProperty<ModuleTestResults>

    @get:OutputFile
    abstract val durationsFile: RegularFileProperty

    @TaskAction
    fun record() {
        val durations = modules.get().flatMap { module ->
            module.junitXmlFiles.mapNotNull(TestRun::read).wallTimeByTestClass()
                .map { (testClass, wallTime) -> ModuleTest(module.modulePath.get(), testClass) to wallTime }
        }
        TestDurations(durations.toMap()).writeTo(durationsFile.get().asFile)
    }
}
