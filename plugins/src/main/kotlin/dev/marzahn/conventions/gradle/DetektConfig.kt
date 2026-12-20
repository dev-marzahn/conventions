package dev.marzahn.conventions.gradle

import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import dev.detekt.gradle.extensions.DetektExtension
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.setProperty
import org.gradle.kotlin.dsl.withType
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

internal const val UNTYPED_DETEKT_TASK = "detekt"

private val TYPED_KMP_PLATFORMS = setOf(KotlinPlatformType.jvm, KotlinPlatformType.androidJvm)

@DisableCachingByDefault(because = "Writing a short text file is cheaper than fetching it from a cache.")
internal abstract class WriteDetektConfig : DefaultTask() {
    @get:Input
    abstract val text: Property<String>

    @get:OutputFile
    abstract val configFile: RegularFileProperty

    @TaskAction
    fun write() {
        configFile.get().asFile.writeText(text.get())
    }
}

private val sharedDetektConfigText: String =
    requireNotNull(WriteDetektConfig::class.java.getResource("detekt.yml")) {
        "The shared detekt config is missing from the plugins artifact."
    }.readText()

internal fun Project.registerSharedDetektConfig(): TaskProvider<WriteDetektConfig> =
    tasks.register<WriteDetektConfig>("writeSharedDetektConfig") {
        description = "Writes the shared detekt config bundled with the convention plugins."
        text.set(sharedDetektConfigText)
        configFile.set(layout.buildDirectory.file("conventions/detekt/shared.yml"))
    }

internal fun isTypedDetektTask(name: String): Boolean =
    name != UNTYPED_DETEKT_TASK && !name.endsWith("SourceSet")

internal fun Detekt.skipSourcesUnder(buildDirectory: Provider<Directory>) {
    val buildRoot = buildDirectory.get().asFile
    exclude { source -> source.file.startsWith(buildRoot) }
}

internal fun String.capitalized(): String = replaceFirstChar(Char::uppercase)

internal fun kmpCompilationSuffix(compilationName: String, targetName: String): String =
    "$compilationName${targetName.capitalized()}"

internal fun detektTaskName(suffix: String): String = "detekt${suffix.capitalized()}"

internal fun detektBaselineTaskName(suffix: String): String = "detektBaseline${suffix.capitalized()}"

internal fun Project.configureKmpBaselines(
    kotlin: KotlinMultiplatformExtension,
    detekt: DetektExtension,
) {
    val extensionBaseline = detekt.baseline
    val typedTargets = kotlin.targets.matching { it.platformType in TYPED_KMP_PLATFORMS }
    val typedTargetNames = objects.setProperty<String>()
    typedTargets.configureEach {
        val targetName = name
        typedTargetNames.add(targetName)
        compilations.configureEach {
            configureKmpCompilationBaselines(
                compilationName = name,
                perTargetSuffix = kmpCompilationSuffix(name, targetName),
                typedTargetNames = typedTargetNames,
                extensionBaseline = extensionBaseline,
            )
        }
    }
}

private fun Project.configureKmpCompilationBaselines(
    compilationName: String,
    perTargetSuffix: String,
    typedTargetNames: Provider<Set<String>>,
    extensionBaseline: RegularFileProperty,
) {
    val projectLayout = layout
    val providerFactory = providers
    val baselineCandidates = extensionBaseline.zip(typedTargetNames) { baseFile, targets ->
        baseFile.asFile.kmpBaselineCandidates(compilationName, perTargetSuffix, targets.size)
    }
    tasks.withType<Detekt>().named { it == detektTaskName(perTargetSuffix) }.configureEach {
        baseline.convention(
            projectLayout.file(
                baselineCandidates.flatMap { candidates ->
                    providerFactory.provider { candidates.firstOrNull(File::exists) }
                },
            ),
        )
    }
    tasks.withType<DetektCreateBaselineTask>().named { it == detektBaselineTaskName(perTargetSuffix) }.configureEach {
        baseline.convention(projectLayout.file(baselineCandidates.map(List<File>::first)))
    }
}

private fun File.kmpBaselineCandidates(
    compilationName: String,
    perTargetSuffix: String,
    typedTargetCount: Int,
): List<File> {
    val primaryVariant = if (typedTargetCount > 1) perTargetSuffix else compilationName
    val variants = listOf(primaryVariant, compilationName).distinct()
    return variants.map(::withDetektVariant) + this
}

private fun File.withDetektVariant(variant: String): File =
    resolveSibling("${name.substringBeforeLast('.')}-$variant.${name.substringAfterLast('.')}")
