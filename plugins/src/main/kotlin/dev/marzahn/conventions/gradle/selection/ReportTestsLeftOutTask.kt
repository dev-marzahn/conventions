package dev.marzahn.conventions.gradle.selection

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

interface ModuleTestsLeftOut {
    @get:Input
    val modulePath: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val leftOutFile: RegularFileProperty
}

@UntrackedTask(because = "Every run says which tests it left out, even when no test has to run again.")
abstract class ReportTestsLeftOutTask : DefaultTask() {
    @get:Nested
    abstract val modules: ListProperty<ModuleTestsLeftOut>

    @TaskAction
    fun report() {
        val testClassesByModule = modules.get()
            .associate { it.modulePath.get() to it.leftOutFile.get().asFile.readLines() }
            .filterValues { it.isNotEmpty() }
            .toSortedMap()
        logger.lifecycle(
            if (testClassesByModule.isEmpty()) {
                "The test budget left no test to the pull request's checks."
            } else {
                testClassesByModule.entries.joinToString(
                    separator = "\n",
                    prefix = "Test classes the test budget left to the pull request's checks " +
                        "(${testClassesByModule.values.sumOf { it.size }}):\n",
                ) { (module, testClasses) -> "  $module: ${testClasses.joinToString()}" }
            },
        )
    }
}
