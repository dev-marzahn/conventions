package dev.marzahn.conventions.gradle

import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import dev.detekt.gradle.extensions.DetektExtension
import java.io.File
import kotlin.io.path.invariantSeparatorsPathString
import org.gradle.api.DefaultTask
import org.gradle.api.DomainObjectCollection
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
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
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget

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

internal fun Project.configureKmpDetekt(
    kotlin: KotlinMultiplatformExtension,
    detekt: DetektExtension,
) {
    val extensionBaseline = detekt.baseline
    val typedTargets = kotlin.targets.matching { it.platformType in TYPED_KMP_PLATFORMS }
    val typedTargetNames = objects.setProperty<String>()
    val extensionBasePath = detekt.basePath
    val sharedSourceRootsConfig = registerKmpSharedSourceRootsConfig(typedTargets, extensionBasePath)
    typedTargets.configureEach {
        val targetName = name
        typedTargetNames.add(targetName)
        compilations.configureEach {
            configureKmpCompilation(
                compilationName = name,
                perTargetSuffix = kmpCompilationSuffix(name, targetName),
                typedTargetNames = typedTargetNames,
                extensionBaseline = extensionBaseline,
                extensionBasePath = extensionBasePath,
                sharedSourceRootsConfig = sharedSourceRootsConfig,
            )
        }
    }
}

private fun Project.registerKmpSharedSourceRootsConfig(
    typedTargets: DomainObjectCollection<KotlinTarget>,
    basePath: DirectoryProperty,
): TaskProvider<WriteDetektConfig> {
    val sharedRootsYaml = basePath.map { baseDir ->
        val normalizedBase = baseDir.asFile.toPath().toAbsolutePath().normalize()
        val compilations = typedTargets.flatMap { it.compilations }
        val targetDefaultSourceSets = compilations.map { it.defaultSourceSet }.toSet()
        val roots = compilations
            .flatMap { it.allKotlinSourceSets - targetDefaultSourceSets }
            .distinct()
            .flatMap { it.kotlin.srcDirs }
            .map { normalizedBase.relativize(it.toPath().toAbsolutePath().normalize()).invariantSeparatorsPathString }
            .distinct()
            .sorted()
        val items = roots.joinToString(", ") { "'${it.replace("'", "''")}'" }
        """
        |conventions:
        |  kmpSharedSourceRoots: [$items]
        |
        """.trimMargin()
    }
    return tasks.register<WriteDetektConfig>("writeKmpSharedSourceRootsConfig") {
        description = "Writes the shared KMP source roots for UnusedImport filtering on typed detekt tasks."
        text.set(sharedRootsYaml)
        configFile.set(layout.buildDirectory.file("conventions/detekt/kmp-shared-source-roots.yml"))
    }
}

private fun Project.configureKmpCompilation(
    compilationName: String,
    perTargetSuffix: String,
    typedTargetNames: Provider<Set<String>>,
    extensionBaseline: RegularFileProperty,
    extensionBasePath: DirectoryProperty,
    sharedSourceRootsConfig: TaskProvider<WriteDetektConfig>,
) {
    val projectLayout = layout
    val providerFactory = providers
    val baselineCandidates = extensionBaseline.zip(typedTargetNames) { baseFile, targets ->
        baseFile.asFile.kmpBaselineCandidates(compilationName, perTargetSuffix, targets.size)
    }
    val basePathString = extensionBasePath.map { it.asFile.absolutePath }
    fun pinSharedSourceRoots(basePath: Property<String>, config: ConfigurableFileCollection) {
        basePath.set(basePathString)
        basePath.disallowChanges()
        config.from(sharedSourceRootsConfig)
    }
    tasks.withType<Detekt>().named { it == detektTaskName(perTargetSuffix) }.configureEach {
        baseline.convention(
            projectLayout.file(
                baselineCandidates.flatMap { candidates ->
                    providerFactory.provider { candidates.firstOrNull(File::exists) }
                },
            ),
        )
        pinSharedSourceRoots(basePath, config)
    }
    tasks.withType<DetektCreateBaselineTask>().named { it == detektBaselineTaskName(perTargetSuffix) }.configureEach {
        baseline.convention(projectLayout.file(baselineCandidates.map(List<File>::first)))
        pinSharedSourceRoots(basePath, config)
    }
}

private fun File.kmpBaselineCandidates(
    compilationName: String,
    perTargetSuffix: String,
    typedTargetCount: Int,
): List<File> {
    val primaryVariant = if (typedTargetCount > 1) perTargetSuffix else compilationName
    val variants = listOf(primaryVariant, compilationName).distinct()
    val stem = name.substringBeforeLast('.')
    val ext = name.substringAfterLast('.')
    return variants.map { variant -> resolveSibling("$stem-$variant.$ext") } + this
}
