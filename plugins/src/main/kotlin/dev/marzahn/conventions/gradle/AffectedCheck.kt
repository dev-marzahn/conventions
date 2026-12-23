package dev.marzahn.conventions.gradle

import com.android.build.api.variant.AndroidComponentsExtension
import dev.marzahn.conventions.gradle.selection.registerTestSelection
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.provider.Property
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.of
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.the
import org.gradle.kotlin.dsl.withType
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

internal const val AFFECTED_CHECK = "affectedCheck"
internal const val AFFECTED_CHECK_PLUGIN = "conventions.affected-check"

interface AffectedCheckExtension {
    val baseBranch: Property<String>
    val testBudget: Property<Duration>
}

internal fun Project.registerAffectedCheck(): TaskProvider<WriteTextFile> {
    if (this != rootProject) {
        throw GradleException("Apply $AFFECTED_CHECK_PLUGIN to the root project, not to $displayName.")
    }
    val extension = extensions.create<AffectedCheckExtension>(AFFECTED_CHECK)
    extension.baseBranch.convention(REMOTE_DEFAULT_BRANCH)
    extension.testBudget.convention(20.seconds)
    val changedFiles = registerChangedFiles(extension.baseBranch)
    registerTestSelection(changedFiles, extension.testBudget)
    val affectedCheck = tasks.register(AFFECTED_CHECK) {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        description = "Compiles every target of every module, runs detekt on the files changed since the base branch " +
            "and runs the fast tests that the change can reach, nearest first, within the test budget."
        dependsOn(changedFiles)
    }
    allprojects { affectedCheck.dependOnCompileTasksOf(this) }
    return changedFiles
}

private fun Project.registerChangedFiles(baseBranch: Property<String>): TaskProvider<WriteTextFile> =
    tasks.register<WriteTextFile>(CHANGED_FILES_TASK) {
        description = "Lists the files that differ from the merge base with the base branch."
        text.set(
            providers.of(ChangedFilesSource::class) {
                parameters.rootDirectory.set(layout.projectDirectory)
                parameters.baseBranch.set(baseBranch)
            },
        )
        file.set(layout.buildDirectory.file("affected-check/changed-files.txt"))
    }

private fun TaskProvider<Task>.dependOnCompileTasksOf(module: Project) {
    module.pluginManager.withPlugin("java") {
        module.the<SourceSetContainer>().all {
            val classesTask = module.absoluteProjectPath(classesTaskName)
            configure { dependsOn(classesTask) }
        }
    }
    module.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        module.the<KotlinMultiplatformExtension>().targets
            .matching { target -> target.platformType != KotlinPlatformType.common }
            .all {
                compilations.all {
                    val kotlinCompile = compileTaskProvider
                    configure { dependsOn(kotlinCompile) }
                }
            }
        configure { dependsOn(module.tasks.withType<JavaCompile>()) }
    }
    listOf("com.android.application", "com.android.library", "com.android.test").forEach { androidPlugin ->
        module.pluginManager.withPlugin(androidPlugin) {
            val androidComponents = module.extensions.getByType(AndroidComponentsExtension::class.java)
            androidComponents.onVariants(androidComponents.selector().withBuildType(DEBUG_BUILD_TYPE)) { variant ->
                variant.components.forEach { component ->
                    val compileSources = module.absoluteProjectPath("compile${component.name.capitalized()}Sources")
                    configure { dependsOn(compileSources) }
                }
            }
        }
    }
}
