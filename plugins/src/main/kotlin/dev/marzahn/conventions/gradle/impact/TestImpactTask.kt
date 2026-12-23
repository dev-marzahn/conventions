package dev.marzahn.conventions.gradle.impact

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

interface ModuleClasses {
    @get:Input
    val projectPath: Property<String>

    @get:Classpath
    val classes: ConfigurableFileCollection
}

@CacheableTask
abstract class TestImpactTask : DefaultTask() {
    @get:Nested
    abstract val testClasses: ModuleClasses

    @get:Nested
    abstract val mainClassesInClassPathOrder: ListProperty<ModuleClasses>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val constantUsesFile: RegularFileProperty

    @get:Input
    abstract val excludedTags: SetProperty<String>

    @get:OutputFile
    abstract val impactFile: RegularFileProperty

    @TaskAction
    fun write() {
        TestImpact.of(
            testClasses = testClasses.read(),
            mainClasses = mainClassesInClassPathOrder.get().map { it.read() },
            constantUses = ConstantUses.read(constantUsesFile.get().asFile),
            excludedTags = excludedTags.get(),
        ).writeTo(impactFile.get().asFile)
    }
}

private fun ModuleClasses.read(): ModuleClassFiles = ModuleClassFiles.read(projectPath.get(), classes)
